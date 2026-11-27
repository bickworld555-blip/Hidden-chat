package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json

/**
 * Native group creation (Stage 1): POST /api/v1/groups { name, memberIds } — the SAME endpoint the web new-group flow
 * uses (src/components/NewGroupFlow.jsx). No crypto: the group's Sender Keys are established lazily on the first
 * [NativeGroupSend] send. Returns the new group's id (bare, without the "group:" chat-id prefix) or null on failure.
 */
object NativeGroupCreate {
    fun create(context: Context, name: String, memberIds: List<String>): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || memberIds.isEmpty()) return null
        val server = NativeServer.from(context) ?: return null
        val res = server.postJson("/api/v1/groups", linkedMapOf<String, Any?>("name" to trimmed, "memberIds" to memberIds))
        if (res == null || res["error"] != null) return null
        return Json.string(res["id"])
    }
}
