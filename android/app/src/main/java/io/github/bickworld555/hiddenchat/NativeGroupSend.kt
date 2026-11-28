package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json
import io.github.bickworld555.hiddenchat.core.crypto.CryptoCore
import io.github.bickworld555.hiddenchat.core.crypto.CryptoCores
import io.github.bickworld555.hiddenchat.core.store.NativeStore
import java.util.UUID

/**
 * Fully-native outgoing GROUP sends — a faithful Kotlin port of the web group path (src/e2e/client.js
 * `sendGroupContent`): fetch the group's members + each member's SIGNED device list, verify + trust every list (reusing
 * [NativeSend.trustedDevices] — the same verify / pin / rollback-refuse as a 1:1 send), seal with the native Sender
 * Keys core ([CryptoCore.encryptGroup]), build the `e2e2:text|{v,sd,…}` group envelope (src/e2e/envelope.js), POST it to
 * `/api/v1/groups/<id>/messages` (or PUT/DELETE for edits/deletes), then `confirmGroupSend`. The counterpart of the
 * native group RECEIVE ([io.github.bickworld555.hiddenchat.core.NativeInbox.openGroup] → `decryptGroup`, persisted by
 * [NativeDelivery]; group reactions/edits/deletes applied by [NativeGroupControl] / [NativeForegroundSocket]).
 *
 * Text (Stage 1) is joined here by media/attachments, structured payloads, reactions (sent as a sealed `ctl:` control,
 * since the server has no group-reaction endpoint), edits and deletes — the group half of checklist item 4.
 *
 * SECURITY-CRITICAL but the crypto itself is the already-unit-tested `encryptGroup`; this only orchestrates it exactly
 * like the web. Every seal+post returns false (so the native UI falls back to the WebView group send, which keeps a
 * keys-missing message pending) when the core is off, this device is not yet in its own trusted list, a member still
 * has no trusted keys, or the server refuses — nothing readable is ever sent.
 */
object NativeGroupSend {
    /** A resolved, verified group send context: this account's identity + every member's trusted device ids. */
    private class Ctx(
        val groupId: String,
        val meUserId: String,
        val meDeviceId: String,
        val core: CryptoCore,
        val server: NativeServer,
        val store: NativeStore,
        val memberDevices: LinkedHashMap<String, List<String>>,
    )

    /**
     * Resolve + verify the group's member devices. null when this device must defer to the WebView (strict end-to-end):
     * the core is off, no session/server/store, this device is not yet in its own trusted list, or a member still has
     * no device with keys (the web throws GroupKeysMissing and holds the message; here the caller falls back).
     */
    private fun context(context: Context, chatId: String): Ctx? {
        if (!chatId.startsWith("group:")) return null
        val groupId = chatId.removePrefix("group:")
        val core = CryptoCores.current() ?: return null
        val session = RelaySession.read(context) ?: return null
        val meUserId = session.userId ?: return null
        val meDeviceId = RelaySession.deviceId(context) ?: return null
        val server = NativeServer.from(context) ?: return null
        val store = NativeStore.get(context) ?: return null

        val res = server.getJson("/api/v1/e2e/groups/${enc(groupId)}/devices") ?: return null
        val members = Json.list(res["members"])?.mapNotNull { Json.string(it) } ?: return null
        val deviceMap = Json.map(res["devices"]) ?: return null
        val signedLists = Json.map(res["signedLists"])
        val memberDevices = LinkedHashMap<String, List<String>>()
        for ((userId, listAny) in deviceMap) {
            val list = Json.list(listAny) ?: continue
            val signed = signedLists?.get(userId)?.let { Json.map(it) }
            val ids = NativeSend.trustedDevices(store, userId, list, signed)
                .mapNotNull { Json.string(Json.map(it)?.get("deviceId")) }
            if (ids.isNotEmpty()) memberDevices[userId] = ids
        }
        val meListed = memberDevices[meUserId]?.contains(meDeviceId) == true
        val missing = members.any { memberDevices[it].isNullOrEmpty() }
        if (!meListed || missing) return null
        return Ctx(groupId, meUserId, meDeviceId, core, server, store, memberDevices)
    }

    /** Seal [inner] with the group's Sender Key → the `e2e2:text` envelope + its keyId (for confirmGroupSend), or null. */
    private fun seal(ctx: Ctx, inner: Map<String, Any?>): Pair<String, String>? {
        val claim: (String, List<String>) -> List<Any?> = { userId, ids ->
            val r = ctx.server.postJson("/api/v1/e2e/users/${enc(userId)}/bundles", linkedMapOf<String, Any?>("deviceIds" to ids))
            Json.list(r?.get("bundles")) ?: emptyList()
        }
        val sealed = try {
            ctx.core.encryptGroup(ctx.groupId, ctx.meUserId, ctx.meDeviceId, ctx.memberDevices, Json.stringify(inner), claim)
        } catch (failed: Throwable) { return null }
        val body = Json.map(sealed["body"]) ?: return null
        val keyId = Json.string(sealed["keyId"]) ?: return null
        val envBody = linkedMapOf<String, Any?>("v" to 2, "sd" to ctx.meDeviceId)
        for ((k, v) in body) envBody[k] = v
        return ("e2e2:text|" + Json.stringify(envBody)) to keyId
    }

    /** POST a sealed group message with a caller-named [messageId]; confirm the Sender Key on success. */
    private fun post(ctx: Ctx, messageId: String, envelope: String, keyId: String): Boolean {
        val result = ctx.server.postJson("/api/v1/groups/${enc(ctx.groupId)}/messages", linkedMapOf<String, Any?>("id" to messageId, "content" to envelope))
        if (result == null || result["error"] != null || Json.string(result["id"]) == null) return false
        ctx.core.confirmGroupSend(ctx.groupId, keyId)
        return true
    }

    private fun nowTime(ts: Long) = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date(ts)).lowercase(java.util.Locale.US)

    /** Seal [text] to the group [chatId] ("group:<id>") and POST it; true only once the server has stored it. */
    fun sendGroupText(context: Context, chatId: String, text: String, replyToId: String? = null, forwarded: Boolean = false): Boolean {
        val ctx = context(context, chatId) ?: return false
        val inner = linkedMapOf<String, Any?>("c" to text)
        if (!replyToId.isNullOrEmpty()) inner["r"] = replyToId          // item 4 replies: same inner `r` the web uses
        if (forwarded) inner["fw"] = 1                                   // item 4 forwarding: same `fw` flag the web uses
        // W7 group disappearing: when this group has a (standard 24h/7d/90d) timer set on this device, carry `ex` seconds
        // INSIDE the encrypted inner — exactly like a 1:1 message (NativeSend). Every recipient (native via
        // NativeDelivery, the web via inner.ex) then expires this message, so it disappears for the whole group with no
        // server or protocol change (the timer rides with the message, not through a server-shared group setting).
        val disappear = NativeDisappear.clean(ctx.store.disappearSeconds(chatId))
        if (disappear > 0) inner["ex"] = disappear
        val (envelope, keyId) = seal(ctx, inner) ?: return false
        val messageId = UUID.randomUUID().toString()
        if (!post(ctx, messageId, envelope, keyId)) return false
        val ts = System.currentTimeMillis()
        try {
            ctx.store.addMessage(chatId, messageId, true, text, nowTime(ts), ts)
            ctx.store.raiseStatusById(messageId, "sent")
            if (!replyToId.isNullOrEmpty()) ctx.store.setReplyTo(chatId, messageId, replyToId)
            if (forwarded) ctx.store.setForwarded(messageId)
            if (disappear > 0) ctx.store.setExpiry(messageId, ts + disappear * 1000) // our own copy expires too
        } catch (ignored: Throwable) { /* echo only */ }
        return true
    }

    /**
     * Group media/attachment (SEND): the attachment reference ("media:…"/"emedia:…"/"voice:…"/"viewonce:…") sealed as
     * the inner `c` with the group Sender Keys, with the carried preview thumbnail (`th`) and optional reply (`r`), POSTed
     * like a text group message. The counterpart receive already renders group media (NativeDelivery). Mirrors the direct
     * [NativeSend.sendMedia].
     */
    fun sendGroupMedia(
        context: Context, chatId: String, content: String, thumb: String?, replyToId: String? = null,
        mediaKind: String = "photo", durationSec: Int = 0,
    ): Boolean {
        val ctx = context(context, chatId) ?: return false
        val inner = linkedMapOf<String, Any?>()
        if (!thumb.isNullOrEmpty()) inner["th"] = thumb
        inner["c"] = content
        if (!replyToId.isNullOrEmpty()) inner["r"] = replyToId
        // W7 group disappearing: a media message in a group with a timer disappears too (same `ex` as text/1:1).
        val disappear = NativeDisappear.clean(ctx.store.disappearSeconds(chatId))
        if (disappear > 0) inner["ex"] = disappear
        val (envelope, keyId) = seal(ctx, inner) ?: return false
        val messageId = UUID.randomUUID().toString()
        if (!post(ctx, messageId, envelope, keyId)) return false
        val ts = System.currentTimeMillis()
        try {
            ctx.store.addMessage(chatId, messageId, true, "", nowTime(ts), ts)
            ctx.store.setMedia(messageId, mediaKind, thumb ?: "", durationSec, content)
            ctx.store.raiseStatusById(messageId, "sent")
            if (!replyToId.isNullOrEmpty()) ctx.store.setReplyTo(chatId, messageId, replyToId)
            if (disappear > 0) ctx.store.setExpiry(messageId, ts + disappear * 1000)
        } catch (ignored: Throwable) { /* echo only */ }
        return true
    }

    /**
     * Group structured attachment (SEND): a `location:`/`contact:` content string sealed as the inner `c` like text, but
     * the optimistic echo shows the MessagePreview label ("📍 Location"/"👤 Contact"). Mirrors [NativeSend.sendStructured].
     */
    fun sendGroupStructured(context: Context, chatId: String, content: String, replyToId: String? = null): Boolean {
        val ctx = context(context, chatId) ?: return false
        val inner = linkedMapOf<String, Any?>("c" to content)
        if (!replyToId.isNullOrEmpty()) inner["r"] = replyToId
        val (envelope, keyId) = seal(ctx, inner) ?: return false
        val messageId = UUID.randomUUID().toString()
        if (!post(ctx, messageId, envelope, keyId)) return false
        val ts = System.currentTimeMillis()
        try {
            ctx.store.addMessage(chatId, messageId, true, MessagePreview.of(content), nowTime(ts), ts)
            ctx.store.raiseStatusById(messageId, "sent")
            if (!replyToId.isNullOrEmpty()) ctx.store.setReplyTo(chatId, messageId, replyToId)
        } catch (ignored: Throwable) { /* echo only */ }
        return true
    }

    /**
     * Group reaction (SEND): the server has no group-reaction endpoint, so a reaction travels as a sealed CONTROL — a
     * normal group message whose decrypted content is `ctl:{op:react,t,g,at,e}` (src/e2e/lifecycle.js controlContent).
     * Every member decrypts it and applies it to their own copy ([NativeGroupControl]); the web applies it the same way
     * (applyGroupControl). [emoji] null/empty removes this account's reaction. Applied locally at once.
     */
    fun sendGroupReaction(context: Context, chatId: String, messageId: String, emoji: String?): Boolean {
        val ctx = context(context, chatId) ?: return false
        val control = linkedMapOf<String, Any?>(
            "op" to "react", "t" to messageId, "g" to ctx.groupId, "at" to System.currentTimeMillis(),
            "e" to (emoji?.takeIf { it.isNotEmpty() }),
        )
        val (envelope, keyId) = seal(ctx, linkedMapOf<String, Any?>("c" to ("ctl:" + Json.stringify(control)))) ?: return false
        if (!post(ctx, UUID.randomUUID().toString(), envelope, keyId)) return false
        try { ctx.store.addReaction(messageId, ctx.meUserId, emoji?.takeIf { it.isNotEmpty() }) } catch (ignored: Throwable) { /* local echo */ }
        return true
    }

    /**
     * Group edit (SEND): seal the new text with the group Sender Keys and PUT it to the message's group endpoint
     * (server/parity.mjs → broadcasts `group:message-edited`). Only text, only the author, within the edit window — the
     * server enforces this and returns an error otherwise. Applied locally at once. Mirrors [NativeSend.editMessage].
     */
    fun editGroupMessage(context: Context, chatId: String, messageId: String, newText: String): Boolean {
        val ctx = context(context, chatId) ?: return false
        val (envelope, keyId) = seal(ctx, linkedMapOf<String, Any?>("c" to newText)) ?: return false
        val result = ctx.server.putJson("/api/v1/groups/${enc(ctx.groupId)}/messages/${enc(messageId)}", linkedMapOf<String, Any?>("content" to envelope))
        if (result == null || result["error"] != null) return false
        ctx.core.confirmGroupSend(ctx.groupId, keyId)
        try { ctx.store.editMessageText(messageId, newText) } catch (ignored: Throwable) { /* local echo */ }
        return true
    }

    /**
     * Group delete-for-everyone (SEND): DELETE the message's group endpoint (server broadcasts `group:message-deleted`).
     * The server enforces author-within-window or group-admin; a rejection leaves the message intact. The placeholder is
     * shown locally at once (optimistic — matching the direct path's confirmed delete).
     */
    fun deleteGroupMessage(context: Context, chatId: String, messageId: String): Boolean {
        if (!chatId.startsWith("group:")) return false
        val groupId = chatId.removePrefix("group:")
        val server = NativeServer.from(context) ?: return false
        val status = server.deletePath("/api/v1/groups/${enc(groupId)}/messages/${enc(messageId)}")
        if (status < 200 || status >= 300) return false
        try { NativeStore.get(context)?.markDeleted(messageId) } catch (ignored: Throwable) { /* local echo */ }
        return true
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
}
