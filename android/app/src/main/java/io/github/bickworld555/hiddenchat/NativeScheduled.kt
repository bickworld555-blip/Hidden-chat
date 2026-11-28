package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json

/**
 * Native scheduled-messages manager (migration W5) — list and cancel the messages waiting to send on this account.
 * Creation already runs natively from the conversation (NativeSend.scheduleText → POST /api/v1/scheduled). This is the
 * other half, pure REST against the audited server (server/extras.mjs):
 *   - list:   GET    /api/v1/scheduled        → the queued messages (ordered by send time)
 *   - cancel: DELETE /api/v1/scheduled/<id>   → remove one (owner-only; 204)
 *
 * The server has no edit/reschedule endpoint (send_at is immutable once queued), and the stored `content` is the sealed
 * E2E envelope the server can't read, so the manager shows the recipient + send time and leaves the body sealed — enough
 * to see what's queued and cancel it. Mirrors the web ScheduledMessages list/cancel (src/components/extras).
 */
object NativeScheduled {
    /** One queued message: who it's for and when it sends. */
    data class ScheduledItem(val id: String, val receiverId: String, val sendAt: Long)

    /** The queued scheduled messages for this account, soonest first; null on failure. */
    fun list(context: Context): List<ScheduledItem>? {
        val server = NativeServer.from(context) ?: return null
        val rows = server.getArray("/api/v1/scheduled") ?: return null
        return rows.mapNotNull { raw ->
            val row = Json.map(raw) ?: return@mapNotNull null
            val id = Json.string(row["id"]) ?: return@mapNotNull null
            val receiverId = Json.string(row["receiverId"]) ?: ""
            val sendAt = Json.safeInteger(row["sendAt"]) ?: 0L
            ScheduledItem(id, receiverId, sendAt)
        }.sortedBy { it.sendAt }
    }

    /** Cancel a queued message (DELETE); true on a 2xx (the server returns 204). */
    fun cancel(context: Context, id: String): Boolean {
        val server = NativeServer.from(context) ?: return false
        return server.deletePath("/api/v1/scheduled/" + java.net.URLEncoder.encode(id, "UTF-8")) in 200..299
    }
}
