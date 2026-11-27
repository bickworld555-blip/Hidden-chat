package io.github.bickworld555.hiddenchat

import android.content.Context

/**
 * A public, read-only view of whether an account session exists on this device, for the native UI (which lives in the
 * .ui package and cannot see the package-private [RelaySession]). The session is still owned and written by the WebView
 * engine (HiddenNative.setSession); this only reads it so the native launcher can decide whether to show the chat list
 * or the native onboarding (AuthScreen). It establishes nothing.
 */
object NativeSession {
    /** True when the WebView engine has handed a session to this device (origin + token + user id present). */
    fun exists(context: Context): Boolean = RelaySession.read(context) != null

    /** The signed-in account id, or null when signed out. */
    fun userId(context: Context): String? = RelaySession.read(context)?.userId
}
