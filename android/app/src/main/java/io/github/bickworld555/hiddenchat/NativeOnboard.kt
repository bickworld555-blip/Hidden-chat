package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json
import io.github.bickworld555.hiddenchat.core.NativeBackground
import io.github.bickworld555.hiddenchat.core.NativeRegistration
import io.github.bickworld555.hiddenchat.core.crypto.CryptoCores
import io.github.bickworld555.hiddenchat.core.store.NativeStore

/**
 * Native session lifecycle — the "acceptSession" half (the web App.jsx acceptSession → activateSession + the engine's
 * key/device-list registration), run ENTIRELY natively from the result the native AuthScreen (NativeAuthApi) got back
 * from /api/v1/auth/register|login. No WebView hand-off: this writes the session, makes native the key owner for the
 * account, installs the native CryptoCore over the Keystore-backed store, then generates + publishes this device's
 * end-to-end keys, signed device list and notification preview key — exactly the steps the plugin already runs
 * ([HiddenNativePlugin.nativeRegister]), reused here so a native sign-in needs no engine.
 *
 * The auth result carries everything needed: `{ token, deviceId, deviceName, user:{ id } }` (server issueSession).
 * Returns true once the session is written (so the native UI's session poll flips to signed-in); the E2E registration
 * runs as part of it. Counterpart of [NativeSignOut].
 */
object NativeOnboard {
    private const val ORIGIN = NativeAuthApi.DEFAULT_ORIGIN

    fun accept(context: Context, raw: String): Boolean {
        val result = runCatching { Json.map(Json.parse(raw)) }.getOrNull() ?: return false
        val token = Json.string(result["token"]) ?: return false
        val deviceId = Json.string(result["deviceId"]) ?: return false
        val userId = Json.string(Json.map(result["user"])?.get("id")) ?: return false
        val app = context.applicationContext

        // 1) Write the native session (token sealed by the Keystore) + this device's id, so the app is signed in.
        if (!RelaySession.save(app, ORIGIN, token, userId, emptySet(), emptySet())) return false
        RelaySession.saveBackground(app, deviceId, emptySet())

        // 2) Make native the key owner for this account and install the native CryptoCore over the native key store.
        NativeBackground.setEnabledForAccount(app, userId)
        NativeBackground.install(app)

        // 3) Generate + publish this device's E2E keys, signed device list and preview key (the audited acceptSession
        // crypto — the same NativeRegistration the plugin runs). Best-effort: a transport hiccup leaves the session
        // written and signed in; the plugin/background register retries on the next cycle.
        val core = CryptoCores.current()
        val store = NativeStore.get(app)
        val server = NativeServer.from(app)
        if (core != null && store != null && server != null) {
            try {
                NativeRegistration.register(core, store, userId, deviceId, server)
                NativeRegistration.publishPreviewKey(core, store, userId, deviceId, PreviewKey.publicKey(app), server)
            } catch (failed: Throwable) {
                android.util.Log.w("NativeOnboard", "e2e registration failed (will retry)", failed)
            }
        }

        // 4) Keep the WebView engine in sync so its session-backed inner options (Tools / Updates) are not signed out on
        // a fresh native login: hand it the SAME auth result (durable pendingAuth) to run its own acceptSession. Native
        // stays primary and the native UI is not disturbed — the WebView consumes this the first time it is brought
        // forward for a handoff tab (takePendingAuth on becoming visible).
        NativeUiBridge.requestAuth(raw)
        return true
    }
}
