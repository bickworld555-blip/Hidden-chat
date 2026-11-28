package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json

/**
 * Read-only status/channel feed for the native Updates tab. Reads the SAME endpoints the web Updates tab uses
 * (GET /api/v1/statuses, GET /api/v1/channels) but only the plaintext metadata — who has a status, when, and whether
 * it is seen — so the native screen can render the status cards and channel rows. The status CONTENT is end-to-end
 * encrypted (statusApi.sealStatus/openContent); viewing a story or posting one still goes through the audited WebView
 * engine, so this does no crypto.
 */
object NativeStatus {
    data class Entry(val id: String, val name: String, val avatar: String, val allSeen: Boolean, val time: String)
    data class Feed(val hasMine: Boolean, val recent: List<Entry>, val seen: List<Entry>)
    data class Channel(val id: String, val name: String, val subtitle: String, val time: String)

    /** The status feed metadata: whether I have an active status, and contacts' entries split into new / already-seen. */
    fun feed(context: Context): Feed? {
        val server = NativeServer.from(context) ?: return null
        val root = server.getJson("/api/v1/statuses") ?: return null
        val hasMine = (Json.list(root["mine"])?.size ?: 0) > 0
        val recent = ArrayList<Entry>()
        val seen = ArrayList<Entry>()
        for (item in Json.list(root["others"]) ?: emptyList()) {
            val entry = Json.map(item) ?: continue
            val user = Json.map(entry["user"]) ?: continue
            val id = Json.string(user["id"]) ?: continue
            val statuses = Json.list(entry["statuses"]) ?: emptyList()
            val allSeen = statuses.isNotEmpty() && statuses.all { Json.map(it)?.get("seen") == true }
            val row = Entry(
                id = id,
                name = Json.string(user["name"])?.takeIf { it.isNotBlank() } ?: (Json.string(user["username"]) ?: id),
                avatar = Json.string(user["avatar"]) ?: "",
                allSeen = allSeen,
                time = relativeTime(Json.string(entry["lastAt"])),
            )
            if (allSeen) seen.add(row) else recent.add(row)
        }
        return Feed(hasMine, recent, seen)
    }

    /** The channels the user follows or owns (GET /api/v1/channels). */
    fun channels(context: Context): List<Channel> {
        val server = NativeServer.from(context) ?: return emptyList()
        val list = server.getArray("/api/v1/channels") ?: return emptyList()
        return list.mapNotNull { item ->
            val m = Json.map(item) ?: return@mapNotNull null
            val id = Json.string(m["id"]) ?: return@mapNotNull null
            val name = Json.string(m["name"]) ?: id
            val lastPost = Json.map(m["lastPost"])
            val subtitle = Json.string(lastPost?.get("preview"))?.takeIf { it.isNotBlank() }
                ?: if (m["mine"] == true) "Your channel" else followerCount(m["followers"])
            Channel(id, name, subtitle, relativeTime(Json.string(lastPost?.get("createdAt"))))
        }
    }

    private fun followerCount(raw: Any?): String {
        val n = (raw as? Number)?.toLong() ?: (raw as? String)?.toLongOrNull() ?: 0L
        return when {
            n <= 0L -> "No followers yet"
            n == 1L -> "1 follower"
            n < 1000L -> "$n followers"
            else -> "${n / 1000}k followers"
        }
    }

    /** A short "now / 5m / 2h / Mon / Nov 3" relative time from an ISO string (≈ the web statusTime/formatChatListTime). */
    private fun relativeTime(iso: String?): String {
        if (iso.isNullOrBlank()) return ""
        val ts = runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }.parse(iso.take(19))?.time
        }.getOrNull() ?: return ""
        val diff = System.currentTimeMillis() - ts
        val min = diff / 60000
        return when {
            min < 1 -> "now"
            min < 60 -> "${min}m ago"
            min < 1440 -> "${min / 60}h ago"
            else -> java.text.SimpleDateFormat("MMM d", java.util.Locale.US).format(java.util.Date(ts))
        }
    }
}
