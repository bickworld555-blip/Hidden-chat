package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json
import io.github.bickworld555.hiddenchat.core.store.NativeStore

/**
 * Native contact management for the native UI (block / unblock / report / delete) plus the read used for the ⋮ menu
 * label. The actions perform the SAME server calls the web engine's audited owner makes (blocksApi.setBlocked, the
 * report endpoint, chatApi.deleteChatOnServer), so the server — the single source of truth — stays authoritative:
 *  - the block list is server-kept and server-enforced (a blocked person's messages are never delivered, calls never
 *    ring), and both this device and the engine read it back from GET /api/v1/blocks, so there is no durable split-brain;
 *  - a chat delete is server-side and BROADCAST to every device, so the engine converges on its own even if it was
 *    evicted while native did the delete.
 * Each action returns false on any failure so the caller can fall back to the audited WebView path. No crypto.
 */
object NativeContacts {
    /** Whether `userId` is on this account's server block list. False when signed out or the request fails. */
    fun isBlocked(context: Context, userId: String): Boolean {
        if (userId.isEmpty()) return false
        val server = NativeServer.from(context) ?: return false
        val list = server.getArray("/api/v1/blocks") ?: return false
        return list.any { Json.string(Json.map(it)?.get("id")) == userId }
    }

    /** Block `userId` on the server (PUT /api/v1/blocks/<id>), mirroring blocksApi.setBlocked(...true). */
    fun block(context: Context, userId: String): Boolean {
        if (userId.isEmpty()) return false
        val server = NativeServer.from(context) ?: return false
        return server.putPath("/api/v1/blocks/${enc(userId)}") in 200..299
    }

    /** Unblock `userId` on the server (DELETE /api/v1/blocks/<id>), mirroring blocksApi.setBlocked(...false). */
    fun unblock(context: Context, userId: String): Boolean {
        if (userId.isEmpty()) return false
        val server = NativeServer.from(context) ?: return false
        return server.deletePath("/api/v1/blocks/${enc(userId)}") in 200..299
    }

    /**
     * Report `userId` (POST /api/v1/users/<id>/report {reason}) and then block them, mirroring the web report flow
     * (ContactInfoDrawer: report then block). True only when both the report POST and the block succeeded.
     */
    fun report(context: Context, userId: String, reason: String?): Boolean {
        if (userId.isEmpty()) return false
        val server = NativeServer.from(context) ?: return false
        // The server requires one of its allowed reasons (server/admin.mjs REPORT_REASONS) — an unknown/empty reason is a
        // 400. With no reason picker in the native menu yet, default to "spam", exactly what the web's report form is
        // pre-selected to. Judge by STATUS (the endpoint answers 2xx with an empty/{reported:true} body, like the web's
        // response.ok check), not by a parsed body.
        val valid = setOf("spam", "harassment", "impersonation", "scam", "inappropriate", "other")
        val chosen = reason?.takeIf { it in valid } ?: "spam"
        val reported = server.postStatus("/api/v1/users/${enc(userId)}/report", linkedMapOf<String, Any?>("reason" to chosen)) in 200..299
        if (!reported) return false
        return block(context, userId)
    }

    /**
     * Delete the direct chat `chatId`: POST /api/v1/chats/<id>/delete (the server hides the thread for this user and
     * broadcasts the change to all their devices), then drop it from the native store so the native list updates at once.
     * Returns true only when the server accepted the delete.
     */
    fun delete(context: Context, chatId: String): Boolean {
        if (chatId.isEmpty()) return false
        val server = NativeServer.from(context) ?: return false
        // Judge by status (the native side does not need the {kept} body — the engine does its own hiddenContacts
        // bookkeeping when it reconciles the server's broadcast).
        if (server.postStatus("/api/v1/chats/${enc(chatId)}/delete", emptyMap()) !in 200..299) return false
        NativeStore.get(context)?.deleteChat(chatId)
        return true
    }

    private fun enc(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")
}
