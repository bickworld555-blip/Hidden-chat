package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json

/**
 * Native broadcast lists (migration W6) — a faithful port of the web BroadcastLists (src/components/extras, server
 * extras.mjs). Management is pure REST against the audited endpoints (no crypto):
 *   - list:   GET    /api/v1/broadcasts        → the owner's lists, each with its members
 *   - create: POST   /api/v1/broadcasts        {name, memberIds}
 *   - rename/members: PUT /api/v1/broadcasts/<id> {name?, memberIds?}
 *   - delete: DELETE /api/v1/broadcasts/<id>
 *
 * There is NO server "broadcast send" endpoint: a broadcast is one message sent privately to many, so [send] fans it
 * out as an ORDINARY direct message to each member who can receive it (the server's anti-spam rule: only people who
 * saved you as a contact — `canReceive`), reusing the proven native 1:1 send (NativeSend.sendText) with the same audited
 * WebView fallback as the conversation. Each recipient gets a normal chat from you, exactly like the web.
 */
object NativeBroadcasts {
    data class Member(val id: String, val name: String, val username: String, val canReceive: Boolean)
    data class BroadcastList(val id: String, val name: String, val members: List<Member>)

    /** The owner's broadcast lists (newest first), each with members; null on failure. */
    fun list(context: Context): List<BroadcastList>? {
        val server = NativeServer.from(context) ?: return null
        val rows = server.getArray("/api/v1/broadcasts") ?: return null
        return rows.mapNotNull { parseList(it) }
    }

    /** Create a list; true on success (the server needs a name + at least one member). */
    fun create(context: Context, name: String, memberIds: List<String>): Boolean {
        val server = NativeServer.from(context) ?: return false
        return server.postJson("/api/v1/broadcasts", linkedMapOf("name" to name, "memberIds" to memberIds)) != null
    }

    /** Rename / replace the members of a list; true on success. */
    fun update(context: Context, id: String, name: String, memberIds: List<String>): Boolean {
        val server = NativeServer.from(context) ?: return false
        return server.putJson("/api/v1/broadcasts/" + enc(id), linkedMapOf("name" to name, "memberIds" to memberIds)) != null
    }

    /** Delete a list; true on a 2xx (the server returns 204). */
    fun delete(context: Context, id: String): Boolean {
        val server = NativeServer.from(context) ?: return false
        return server.deletePath("/api/v1/broadcasts/" + enc(id)) in 200..299
    }

    /**
     * Fan [text] out to every member who can receive it — a normal direct message each, native-first with the audited
     * WebView fallback (exactly the conversation's send path). Returns the number of recipients it dispatched to.
     */
    fun send(context: Context, list: BroadcastList, text: String): Int {
        val recipients = list.members.filter { it.canReceive }
        for (member in recipients) {
            val sent = try { NativeSend.sendText(context, member.id, text) } catch (ignored: Throwable) { false }
            if (!sent) NativeUiBridge.requestSend(member.id, text, null)
        }
        return recipients.size
    }

    private fun parseList(raw: Any?): BroadcastList? {
        val row = Json.map(raw) ?: return null
        val id = Json.string(row["id"]) ?: return null
        val name = Json.string(row["name"]) ?: ""
        val members = (Json.list(row["members"]) ?: emptyList()).mapNotNull { memberRaw ->
            val m = Json.map(memberRaw) ?: return@mapNotNull null
            val mid = Json.string(m["id"]) ?: return@mapNotNull null
            Member(mid, Json.string(m["name"]) ?: mid, Json.string(m["username"]) ?: "", m["canReceive"] == true)
        }
        return BroadcastList(id, name, members)
    }

    private fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8")
}
