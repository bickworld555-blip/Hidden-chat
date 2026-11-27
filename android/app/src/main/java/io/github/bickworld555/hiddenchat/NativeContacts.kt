package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json

/**
 * Read-only contact state for the native UI (Phase 1). The contact-management ACTIONS (block/unblock/report/delete)
 * run through the WebView engine's audited owner (store.blockChat/unblockChat/deleteChat + the report endpoint); this
 * only READS the server block list (GET /api/v1/blocks) so the conversation ⋮ menu can show the right block/unblock
 * label. No crypto, no writes.
 */
object NativeContacts {
    /** Whether `userId` is on this account's server block list. False when signed out or the request fails. */
    fun isBlocked(context: Context, userId: String): Boolean {
        if (userId.isEmpty()) return false
        val server = NativeServer.from(context) ?: return false
        val list = server.getArray("/api/v1/blocks") ?: return false
        return list.any { Json.string(Json.map(it)?.get("id")) == userId }
    }
}
