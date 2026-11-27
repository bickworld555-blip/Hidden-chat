package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json

/**
 * Profile data + edits for the native Profile screen (Phase 1). Reads an authenticated GET /api/v1/me through the
 * shared [NativeServer] (which carries the Authorization and X-HM-Client headers the server requires — a plain request
 * without the client-version header is rejected with update_required). Editing the display name (PATCH /api/v1/me) and
 * the photo (PUT/DELETE /api/v1/me/avatar) use the SAME audited endpoints the WebView uses; the server broadcasts the
 * profile change to every device, so the WebView engine picks it up over its socket with no extra signal. No E2E
 * crypto, no identity change. Returns null when there is no session or a request fails.
 */
object NativeProfile {
    const val MAX_DISPLAY_NAME = 40

    data class Info(
        val name: String,
        val username: String,
        val number: String,
        val deviceName: String,
        val userId: String,
        val avatar: String,
    )

    fun load(context: Context): Info? {
        val server = NativeServer.from(context) ?: return null
        val json = server.getJson("/api/v1/me") ?: return null
        return infoFrom(context, json)
    }

    private fun infoFrom(context: Context, json: Map<String, Any?>): Info {
        val user = Json.map(json["user"]) ?: emptyMap()
        val device = Json.map(json["device"]) ?: emptyMap()
        return Info(
            name = firstNonBlank(Json.string(user["name"]), Json.string(user["displayName"])),
            username = Json.string(user["username"]) ?: "",
            number = firstNonBlank(Json.string(user["number"]), Json.string(user["accountNumber"])),
            deviceName = Json.string(device["name"]) ?: "",
            userId = RelaySession.read(context)?.userId ?: "",
            avatar = Json.string(user["avatar"]) ?: "",
        )
    }

    /** Collapse whitespace, strip control characters and trim — the same normalization as the web profile.js. */
    fun normalizeDisplayName(raw: String?): String =
        (raw ?: "").replace(Regex("\\s+"), " ").replace(Regex("[\\u0000-\\u001f\\u007f]"), "").trim()

    /** The validation message for a candidate display name, or "" when it is acceptable (mirrors profile.js). */
    fun displayNameError(raw: String?): String {
        val name = normalizeDisplayName(raw)
        if (name.isEmpty()) return "Enter a display name."
        if (name.length > MAX_DISPLAY_NAME) return "Display names can be up to $MAX_DISPLAY_NAME characters."
        return ""
    }

    /**
     * PATCH /api/v1/me with the normalized display name. Returns the saved name on success (the server echoes the
     * stored `user`), or null if the request failed. The caller validates with [displayNameError] first.
     */
    fun updateName(context: Context, raw: String): String? {
        val server = NativeServer.from(context) ?: return null
        val name = normalizeDisplayName(raw)
        if (displayNameError(name).isNotEmpty()) return null
        val json = server.patchJson("/api/v1/me", mapOf("name" to name)) ?: return null
        val user = Json.map(json["user"]) ?: return null
        return Json.string(user["name"]) ?: name
    }

    /**
     * PUT /api/v1/me/avatar with the raw image bytes (the image's own Content-Type). Returns the new avatar path on
     * success, or null on failure (e.g. too large, or an unsupported type the server rejects with 415).
     */
    fun updateAvatar(context: Context, bytes: ByteArray, contentType: String): String? {
        val server = NativeServer.from(context) ?: return null
        val json = server.putBytes("/api/v1/me/avatar", bytes, contentType) ?: return null
        val user = Json.map(json["user"]) ?: return null
        return Json.string(user["avatar"]) ?: ""
    }

    /** DELETE /api/v1/me/avatar — removes the profile photo. Returns true on success. */
    fun removeAvatar(context: Context): Boolean {
        val server = NativeServer.from(context) ?: return false
        return server.deletePath("/api/v1/me/avatar") in 200..299
    }

    private fun firstNonBlank(vararg values: String?): String =
        values.firstOrNull { !it.isNullOrBlank() } ?: ""
}
