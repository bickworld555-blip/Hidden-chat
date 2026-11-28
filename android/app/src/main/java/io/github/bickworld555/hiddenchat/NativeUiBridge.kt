package io.github.bickworld555.hiddenchat

/**
 * The seam the native (Compose) UI uses to ask the web app to do something that still lives in the WebView — for now,
 * SENDING a message. Sending needs the signed-device-list trust model (seal to the right devices, pin the account key),
 * which is audited in the web E2E engine (src/e2e/client.js sealDirect); rather than port that security-critical logic
 * natively unverified, the native composer hands the plaintext here and the web app seals + relays it over its proven
 * path. The sent message comes back to the native UI through the normal store→NativeStore mirror.
 *
 * Interim: the native UI still depends on the live WebView for WRITES. A fully-native send (porting the device-list
 * trust) is a later, verification-gated step. Reads are already fully native (NativeStore).
 */
object NativeUiBridge {
    /** How the bridge reaches the web app (wired to the plugin's notifyListeners in HiddenNativePlugin.load()). */
    fun interface Emitter {
        fun emit(event: String, data: Map<String, Any?>)
    }

    @Volatile
    var emitter: Emitter? = null

    /**
     * Ask the web app to send `text` to `chatId` through its end-to-end send path, carrying the reply target
     * (`replyToId`, inner `r`) when this is a reply. The native seal path (NativeSend.sendText) already carries the
     * reply; this fallback now carries it too, so a reply is never downgraded to a plain message.
     */
    fun requestSend(chatId: String, text: String, replyToId: String? = null) {
        if (chatId.isEmpty() || text.isEmpty()) return
        val data = HashMap<String, Any?>()
        data["chatId"] = chatId
        data["text"] = text
        if (!replyToId.isNullOrEmpty()) data["replyToId"] = replyToId
        emitter?.emit("nativeUiSend", data)
    }

    /**
     * Phase 5 scheduled messages: ask the web app to seal `text` for `chatId` and store it on the server to be
     * delivered at `sendAt` (epoch ms) — `POST /api/v1/scheduled`, the same path the WebView uses. Sealed now for the
     * contact's current devices. The native UI has no crypto core, so the web app does the seal + the API call.
     */
    fun requestSchedule(chatId: String, text: String, sendAt: Long) {
        if (chatId.isEmpty() || text.isEmpty() || sendAt <= 0L) return
        emitter?.emit("nativeUiSchedule", mapOf("chatId" to chatId, "text" to text, "sendAt" to sendAt))
    }

    /**
     * Phase 5 media: ask the web app to send an already-uploaded, encrypted attachment (its "emedia:" ref) to `chatId`
     * through the same audited end-to-end send path, carrying the preview thumbnail (inner `th`). The native side did
     * the encryption + upload; the web app only seals the ref + relays it (no re-upload). Used when the native seal
     * path (NativeSend.sendMedia) is unavailable because the native crypto core is off (the default today).
     */
    fun requestSendMedia(chatId: String, content: String, thumb: String?) {
        if (chatId.isEmpty() || content.isEmpty()) return
        emitter?.emit("nativeUiSend", mapOf("chatId" to chatId, "content" to content, "thumb" to (thumb ?: "")))
    }

    /** Ask the web app to load `chatId`'s message window (if not loaded) and mirror it, so the native conversation
     *  shows messages even for a chat the start-up window did not reach. */
    fun requestMessages(chatId: String) {
        if (chatId.isEmpty()) return
        emitter?.emit("nativeUiOpenChat", mapOf("chatId" to chatId))
    }

    /**
     * Ask the web app to release (active=true) or take back (active=false) the one foreground relay socket, so native
     * can own it without a second online connection decrypting the same messages (checklist item 1). On active=true the
     * web app suspends its RealtimeClient and calls back `webViewSocketReleased`, which starts [NativeForegroundSocket].
     */
    fun requestSocketHandover(active: Boolean) {
        emitter?.emit("nativeSocketHandover", mapOf("active" to active))
    }

    /** The last auth result handed over but not yet consumed by the WebView engine (durable across a frozen WebView). */
    @Volatile
    var pendingAuth: String? = null

    /**
     * Phase 1 native onboarding: hand the server's EXACT session result (the raw JSON body of a successful
     * /api/v1/auth/register or /login) to the WebView engine, which runs the audited `acceptSession` — activating the
     * session and performing the E2E key/device-list registration. The native side did only the HTTP; all crypto and
     * session setup stay in the one audited owner. `raw` is passed through verbatim (the web does JSON.parse) so no
     * field is lost in a re-serialization.
     *
     * Delivery is durable: the native UI covers (and the OS freezes) the WebView, so a live `emit` can be dropped. The
     * result is STORED here and also emitted; the web pulls it with `takePendingAuth` as soon as it becomes visible
     * (the native side brings the WebView to the front right after this), so the handoff cannot be lost to a freeze.
     * Returns false only when the bridge is not wired at all (no WebView loaded yet).
     */
    fun requestAuth(raw: String): Boolean {
        if (raw.isBlank()) return false
        pendingAuth = raw
        emitter?.emit("nativeAuth", mapOf("raw" to raw))
        return emitter != null
    }

    /** The web calls this (when it becomes visible) to consume a pending auth result; returns it once, then clears it. */
    fun takePendingAuth(): String? {
        val raw = pendingAuth
        pendingAuth = null
        return raw
    }

    /** A tab the native UI asked the WebView to show (Calls/Updates/Tools), durable across a frozen WebView. */
    @Volatile
    var pendingTab: String? = null

    /**
     * Whether the user is viewing a web tab (Calls/Updates/Tools) handed off from the native home. In-memory (cleared on
     * process death, so a fresh launch always starts on native Chats), set BEFORE the WebView is brought forward so the
     * web app's auto-"cover with the native UI" effects see it with no race and leave the WebView showing — exactly how
     * callBusy() keeps the native UI off the call screen. Stays set for the session (the WebView is the full app once a
     * tab is opened); the user returns to native Chats by relaunching.
     */
    @Volatile
    var webTabMode: Boolean = false

    /**
     * Mirror the web app's own navigation (src/components/MobileBottomNav.jsx): the native home has the SAME bottom
     * tabs, but Calls / Updates / Tools are rich web views (CallsView / UpdatesView / ToolsView — call history, status,
     * the business hub). Rather than re-invent them natively, selecting one asks the WebView to switch to that tab
     * (`mobileActiveTab`) and the native side brings the WebView to the front right after. Stored durably + emitted,
     * like the call handoff, so a frozen WebView never loses it; the web consumes it on becoming visible
     * (`takePendingTab`) and does NOT re-cover with the native UI while a tab is pending.
     */
    fun requestShowTab(tab: String) {
        if (tab.isEmpty()) return
        pendingTab = tab
        webTabMode = true
        emitter?.emit("nativeUiTab", mapOf("tab" to tab))
    }

    /** The web consumes a pending native-UI tab (on becoming visible); returns it once, then clears it. */
    fun takePendingTab(): String? {
        val tab = pendingTab
        pendingTab = null
        return tab
    }

    /** A call the native UI asked to start but the (possibly frozen) WebView has not consumed yet: {peerId, mode}. */
    @Volatile
    var pendingCall: Map<String, Any?>? = null

    /**
     * Start an outgoing voice/video call to `peerId` from the native conversation. The WebView engine owns call
     * signaling and the call screen (and the media, via the native engine when `hm_native_calls` is on), so this just
     * asks it to place the call through the SAME path a missed-call "call back" uses (App.jsx initiateCall). Stored
     * durably (the native UI covers/freezes the WebView, so a live emit can be dropped) and also emitted; the native
     * side brings the WebView to the front right after, and the web consumes this on becoming visible.
     */
    fun requestCall(peerId: String, video: Boolean) {
        if (peerId.isEmpty()) return
        val data = mapOf("peerId" to peerId, "mode" to if (video) "video" else "audio")
        pendingCall = data
        emitter?.emit("callBack", data)
    }

    /** The web consumes a pending native-UI call (on becoming visible); returns it once, then clears it. */
    fun takePendingCall(): Map<String, Any?>? {
        val call = pendingCall
        pendingCall = null
        return call
    }

    /** A sign-out the native Settings asked for but the (possibly frozen) WebView has not run yet. */
    @Volatile
    var pendingSignOut: Boolean = false

    /**
     * Phase 1 native self sign-out: ask the WebView engine to run its audited logout for the current account (server
     * logout + native E2E key wipe + session clear). The engine owns the session (relay:session, accounts, E2E keys),
     * so sign-out runs there, not natively, to avoid a half-cleared session. Durable (stored + emitted) like the auth
     * handoff, so a frozen WebView never loses it; the native UI then waits for the session to disappear and returns to
     * onboarding. The native side does NOT bring the engine forward — the engine stays headless behind the native UI.
     */
    fun requestSignOut() {
        pendingSignOut = true
        emitter?.emit("nativeUiSignOut", emptyMap())
    }

    /** The web consumes a pending sign-out (on becoming visible); returns true once, then clears it. */
    fun takePendingSignOut(): Boolean {
        val pending = pendingSignOut
        pendingSignOut = false
        return pending
    }

    /**
     * Phase 1 contact management: ask the WebView engine to block/unblock/report/delete a direct chat through its
     * audited owner (store.blockChat/unblockChat/deleteChat + the report endpoint), so the server block list, the local
     * block periods, the delete and the reconcile all stay in one place and mirror back to the native UI. `action` is
     * "block" | "unblock" | "report" | "delete"; `reason` is carried for a report. No crypto, no session change.
     */
    fun requestContactAction(chatId: String, action: String, reason: String? = null) {
        if (chatId.isEmpty() || action.isEmpty()) return
        val data = HashMap<String, Any?>()
        data["chatId"] = chatId
        data["action"] = action
        if (!reason.isNullOrEmpty()) data["reason"] = reason
        emitter?.emit("nativeUiContact", data)
    }

    /** A favourite toggle the native Calls screen asked for but the (possibly frozen) WebView has not run yet. */
    @Volatile
    var pendingFavourite: String? = null

    /**
     * Calls tab: toggle a chat's Favourites membership. Favourites are an engine-owned preference (src/store.js
     * favouriteChatIds); the native Calls screen asks the engine's audited owner to flip it, and the change mirrors back
     * through the favourites projection. Durable (stored + emitted) so a frozen WebView never loses the toggle.
     */
    fun requestFavourite(chatId: String) {
        if (chatId.isEmpty()) return
        pendingFavourite = chatId
        emitter?.emit("nativeUiFavourite", mapOf("chatId" to chatId))
    }

    /** The web consumes a pending favourite toggle (on becoming visible); returns it once, then clears it. */
    fun takePendingFavourite(): String? {
        val id = pendingFavourite
        pendingFavourite = null
        return id
    }
}
