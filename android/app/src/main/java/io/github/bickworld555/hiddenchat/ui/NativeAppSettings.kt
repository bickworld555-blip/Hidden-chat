package io.github.bickworld555.hiddenchat.ui

import android.content.Context

/**
 * The native UI's own display/accessibility preferences — the settings the native Settings tree owns outright, with no
 * server or WebView involvement: the app Theme (Settings › Chats › Theme), the Accessibility font size, "increase
 * contrast" and "reduce motion", the default chat wallpaper, and the App language choice.
 *
 * These are purely local presentation choices, so they live in their own SharedPreferences file (separate from the
 * security prefs `hm_native_ui`) and never touch the crypto core, the session, or the backend. Theme and font size are
 * applied live by [io.github.bickworld555.hiddenchat.ui.theme.HiddenTheme]; the language choice is recorded for parity
 * but the native strings stay English until localized resources ship (the WhatsApp-Business languages are English,
 * বাংলা and हिन्दी, kept on English for now).
 */
object NativeAppSettings {
    private const val PREFS = "hm_native_prefs"

    private const val KEY_THEME = "theme_mode"        // "system" | "light" | "dark"
    private const val KEY_FONT = "font_size"          // "small" | "normal" | "large" | "xlarge"
    private const val KEY_CONTRAST = "increase_contrast"
    private const val KEY_MOTION = "reduce_motion"
    private const val KEY_WALLPAPER = "chat_wallpaper" // a wallpaper id, or "default"
    private const val KEY_LANGUAGE = "app_language"    // "en" | "bn" | "hi"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // --- Theme -----------------------------------------------------------------------------------------------------
    /** "system" (default), "light" or "dark". */
    fun themeMode(context: Context): String = prefs(context).getString(KEY_THEME, "system") ?: "system"
    fun setThemeMode(context: Context, mode: String) { prefs(context).edit().putString(KEY_THEME, mode).apply() }

    /** The dark/light override HiddenTheme takes: null follows the system, true/false force dark/light. */
    fun themeOverride(context: Context): Boolean? = when (themeMode(context)) {
        "light" -> false
        "dark" -> true
        else -> null
    }

    // --- Font size (Accessibility) ---------------------------------------------------------------------------------
    /** The stored font-size id; "normal" by default. */
    fun fontSize(context: Context): String = prefs(context).getString(KEY_FONT, "normal") ?: "normal"
    fun setFontSize(context: Context, id: String) { prefs(context).edit().putString(KEY_FONT, id).apply() }

    /** The font-size id as a text-scale multiplier for HiddenTheme (bounded, so fixed-height rows stay legible). */
    fun fontScale(context: Context): Float = when (fontSize(context)) {
        "small" -> 0.85f
        "large" -> 1.15f
        "xlarge" -> 1.3f
        else -> 1f
    }

    // --- Accessibility toggles -------------------------------------------------------------------------------------
    fun increaseContrast(context: Context): Boolean = prefs(context).getBoolean(KEY_CONTRAST, false)
    fun setIncreaseContrast(context: Context, on: Boolean) { prefs(context).edit().putBoolean(KEY_CONTRAST, on).apply() }

    fun reduceMotion(context: Context): Boolean = prefs(context).getBoolean(KEY_MOTION, false)
    fun setReduceMotion(context: Context, on: Boolean) { prefs(context).edit().putBoolean(KEY_MOTION, on).apply() }

    // --- Default chat wallpaper ------------------------------------------------------------------------------------
    fun wallpaper(context: Context): String = prefs(context).getString(KEY_WALLPAPER, "default") ?: "default"
    fun setWallpaper(context: Context, id: String) { prefs(context).edit().putString(KEY_WALLPAPER, id).apply() }

    // --- App language ----------------------------------------------------------------------------------------------
    /** The chosen language code; "en" by default (kept on English for now). */
    fun language(context: Context): String = prefs(context).getString(KEY_LANGUAGE, "en") ?: "en"
    fun setLanguage(context: Context, code: String) { prefs(context).edit().putString(KEY_LANGUAGE, code).apply() }
}
