package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.NativeBackground
import io.github.bickworld555.hiddenchat.core.crypto.CryptoCores
import io.github.bickworld555.hiddenchat.core.store.NativeStore

/**
 * Native session lifecycle — the sign-out half (the web App.jsx logout: server logout + nativeWipeE2e + session clear),
 * run ENTIRELY natively. No WebView hand-off: tell the server to end this session, wipe this device's native end-to-end
 * keys (identity, account key, prekeys, ratchet sessions), uninstall + disable the native CryptoCore, then clear the
 * stored session. The native UI's session poll then sees the session gone and returns to onboarding. Counterpart of
 * [NativeOnboard].
 *
 * Order matters: the server logout uses the still-stored token, so it runs before the session is cleared. Every step is
 * best-effort and idempotent — a failed server logout (the token may already be invalid) must not stop the local wipe.
 */
object NativeSignOut {
    fun signOut(context: Context): Boolean {
        val app = context.applicationContext

        // 1) End this session on the server while the token is still stored (POST /api/v1/auth/logout deletes it).
        try { NativeServer.from(app)?.postStatus("/api/v1/auth/logout", emptyMap()) } catch (ignored: Throwable) { /* already invalid */ }

        // 2) Wipe this device's native E2E keys — in-memory core state and the persisted Keystore-backed records.
        try { CryptoCores.current()?.wipe() } catch (ignored: Throwable) { /* nothing live */ }
        try { NativeStore.get(app)?.clear() } catch (ignored: Throwable) { /* already empty */ }

        // 3) Disable + uninstall the native core for this account, then clear the stored session.
        NativeBackground.setEnabledForAccount(app, null)
        CryptoCores.install(null)
        RelaySession.clear(app)

        // 4) Keep the WebView engine in sync: run its own logout (clears its JS session + account store, headless — it
        // listens for the nativeUiSignOut event) and drop any pending native-auth result so a stale session can never
        // re-sign-in a handoff tab after sign-out.
        NativeUiBridge.requestSignOut()
        NativeUiBridge.pendingAuth = null
        return true
    }
}
