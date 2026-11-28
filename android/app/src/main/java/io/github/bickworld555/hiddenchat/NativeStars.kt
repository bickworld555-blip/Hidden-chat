package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json
import io.github.bickworld555.hiddenchat.core.store.NativeStore

/**
 * Native starred messages (migration W4) — a faithful port of the web's account-synced stars (server/parity.mjs
 * `/api/v1/stars`, src/accountData.js `toggleStar`/`listStars`). Stars live on the account and sync to every device
 * (the server broadcasts `stars:changed`), so this is pure REST against the audited endpoints — no crypto:
 *   - list:   GET    /api/v1/stars        → the starred messages (newest first)
 *   - star:   PUT    /api/v1/stars/<id>   (the server derives the chat and enforces membership)
 *   - unstar: DELETE /api/v1/stars/<id>
 *
 * The server returns each star's stored `content` (an E2E envelope it cannot read), so the preview text comes from THIS
 * device's decrypted projection (NativeStore.chat_messages) when the message is held locally — which it is for any
 * message the user could have starred — else a neutral per-type label (MessagePreview). In the app package so it can
 * read the package-private MessagePreview + session.
 */
object NativeStars {
    /** One starred message, enough to list it and open its chat. [chatKey] is a user id or "group:<id>". */
    data class StarItem(
        val messageId: String,
        val chatKey: String,
        val senderName: String,
        val timestamp: String,
        val groupName: String?,
        val preview: String,
    )

    /** The starred messages for this account, newest first; null on failure. */
    fun list(context: Context): List<StarItem>? {
        val server = NativeServer.from(context) ?: return null
        val rows = server.getArray("/api/v1/stars") ?: return null
        val store = NativeStore.get(context)
        return rows.mapNotNull { raw ->
            val row = Json.map(raw) ?: return@mapNotNull null
            val messageId = Json.string(row["messageId"]) ?: return@mapNotNull null
            val chatKey = Json.string(row["chatKey"]) ?: return@mapNotNull null
            val content = Json.string(row["content"]) ?: ""
            // Prefer the locally-decrypted text; fall back to a neutral label when the message isn't held on this device.
            val local = store?.messageTextById(messageId)
            val preview = when {
                local != null && local.isNotBlank() -> local
                local == "" -> "🚫 Message deleted"
                else -> MessagePreview.of(content)
            }
            StarItem(
                messageId = messageId,
                chatKey = chatKey,
                senderName = Json.string(row["senderName"]) ?: "",
                timestamp = Json.string(row["timestamp"]) ?: "",
                groupName = Json.string(row["groupName"]),
                preview = preview,
            )
        }
    }

    /** The ids of the current account's starred messages, for showing the ★ in a conversation; empty set on failure. */
    fun ids(context: Context): Set<String> = list(context)?.map { it.messageId }?.toSet() ?: emptySet()

    /** Star a message (PUT); true on a 2xx. The server derives the chat and enforces that the caller may see it. */
    fun star(context: Context, messageId: String): Boolean {
        val server = NativeServer.from(context) ?: return false
        return server.putPath("/api/v1/stars/" + java.net.URLEncoder.encode(messageId, "UTF-8")) in 200..299
    }

    /** Unstar a message (DELETE); true on a 2xx. */
    fun unstar(context: Context, messageId: String): Boolean {
        val server = NativeServer.from(context) ?: return false
        return server.deletePath("/api/v1/stars/" + java.net.URLEncoder.encode(messageId, "UTF-8")) in 200..299
    }
}
