package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json
import io.github.bickworld555.hiddenchat.core.crypto.CryptoCores
import io.github.bickworld555.hiddenchat.core.store.NativeStore
import java.util.UUID

/**
 * Fully-native outgoing GROUP TEXT send (Stage 1) — a faithful Kotlin port of the web group send path
 * (src/e2e/client.js `sendGroupContent`): fetch the group's members + each member's SIGNED device list, verify + trust
 * every list (reusing [NativeSend.trustedDevices] — the same verify / pin / rollback-refuse as a 1:1 send), seal with
 * the native Sender Keys core ([io.github.bickworld555.hiddenchat.core.crypto.CryptoCore.encryptGroup]), build the
 * `e2e2:text|{v,sd,mh,g,x?}` group envelope (src/e2e/envelope.js), POST it to `/api/v1/groups/<id>/messages`, then
 * `confirmGroupSend` so the sender-key distribution stops being attached. The counterpart of the existing native group
 * RECEIVE ([io.github.bickworld555.hiddenchat.core.NativeInbox.openGroup] → `decryptGroup`, persisted by
 * [NativeDelivery]).
 *
 * SECURITY-CRITICAL but the crypto itself is the already-unit-tested `encryptGroup`; this only orchestrates it exactly
 * like the web. Returns false (so the native UI falls back to the WebView group send, which keeps a keys-missing
 * message pending) when the core is off, this device is not yet in its own trusted list, a member still has no trusted
 * keys, or the server refuses — nothing readable is ever sent.
 */
object NativeGroupSend {
    /** Seal [text] to the group [chatId] ("group:<id>") and POST it; true only once the server has stored it. */
    fun sendGroupText(context: Context, chatId: String, text: String, replyToId: String? = null, forwarded: Boolean = false): Boolean {
        if (!chatId.startsWith("group:")) return false
        val groupId = chatId.removePrefix("group:")
        val core = CryptoCores.current() ?: return false
        val session = RelaySession.read(context) ?: return false
        val meUserId = session.userId ?: return false
        val meDeviceId = RelaySession.deviceId(context) ?: return false
        val server = NativeServer.from(context) ?: return false
        val store = NativeStore.get(context) ?: return false

        // The group's members + every member's signed device list (plural `signedLists`, keyed by user — unlike the 1:1
        // `signedList`). Verify + trust each with the SAME machinery a direct send uses, so the server cannot inject a
        // device into any member.
        val res = server.getJson("/api/v1/e2e/groups/${enc(groupId)}/devices") ?: return false
        val members = Json.list(res["members"])?.mapNotNull { Json.string(it) } ?: return false
        val deviceMap = Json.map(res["devices"]) ?: return false
        val signedLists = Json.map(res["signedLists"])
        val memberDevices = LinkedHashMap<String, List<String>>()
        for ((userId, listAny) in deviceMap) {
            val list = Json.list(listAny) ?: continue
            val signed = signedLists?.get(userId)?.let { Json.map(it) }
            val ids = NativeSend.trustedDevices(store, userId, list, signed)
                .mapNotNull { Json.string(Json.map(it)?.get("deviceId")) }
            if (ids.isNotEmpty()) memberDevices[userId] = ids
        }
        // Strict end-to-end: never send while this device is not in its own trusted list, or while any member still has
        // no device with keys (the web throws GroupKeysMissing and holds the message; here we defer to the WebView path).
        val meListed = memberDevices[meUserId]?.contains(meDeviceId) == true
        val missing = members.any { memberDevices[it].isNullOrEmpty() }
        if (!meListed || missing) return false

        val inner = linkedMapOf<String, Any?>("c" to text)
        if (!replyToId.isNullOrEmpty()) inner["r"] = replyToId        // item 4 replies: same inner `r` the web uses
        if (forwarded) inner["fw"] = 1                                 // item 4 forwarding: same `fw` flag the web uses

        val claim: (String, List<String>) -> List<Any?> = { userId, ids ->
            val r = server.postJson("/api/v1/e2e/users/${enc(userId)}/bundles", linkedMapOf<String, Any?>("deviceIds" to ids))
            Json.list(r?.get("bundles")) ?: emptyList()
        }
        val sealed = try {
            core.encryptGroup(groupId, meUserId, meDeviceId, memberDevices, Json.stringify(inner), claim)
        } catch (failed: Throwable) { return false }
        val body = Json.map(sealed["body"]) ?: return false
        val keyId = Json.string(sealed["keyId"]) ?: return false
        // buildEnvelope(routing="text", { sd, ...body }) → e2e2:text|{v:2, sd, mh, g, x?} (src/e2e/envelope.js).
        val envBody = linkedMapOf<String, Any?>("v" to 2, "sd" to meDeviceId)
        for ((k, v) in body) envBody[k] = v
        val envelope = "e2e2:text|" + Json.stringify(envBody)

        // Name the message ourselves (the server accepts a UUID `id`) so the optimistic echo uses the final id and the
        // server's own group:message broadcast back to this account de-dupes against it by id.
        val messageId = UUID.randomUUID().toString()
        val result = server.postJson("/api/v1/groups/${enc(groupId)}/messages", linkedMapOf<String, Any?>("id" to messageId, "content" to envelope))
        if (result == null || result["error"] != null || Json.string(result["id"]) == null) return false
        core.confirmGroupSend(groupId, keyId)

        // Optimistic local echo so the group conversation shows the sent message at once (keyed by the "group:<id>" chat
        // id, matching the received-message + mirrored-list scheme).
        val ts = System.currentTimeMillis()
        val time = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date(ts)).lowercase(java.util.Locale.US)
        try {
            store.addMessage(chatId, messageId, true, text, time, ts)
            store.raiseStatusById(messageId, "sent")
            if (!replyToId.isNullOrEmpty()) store.setReplyTo(chatId, messageId, replyToId)
            if (forwarded) store.setForwarded(messageId)
        } catch (ignored: Throwable) { /* echo only */ }
        return true
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
}
