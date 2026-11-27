package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json

/**
 * Read-only profile data for the native Profile screen (Phase 1). An authenticated GET /api/v1/me through the shared
 * [NativeServer] (which carries the Authorization and X-HM-Client headers the server requires — a plain request without
 * the client-version header is rejected with update_required). No E2E crypto, no writes. Returns null when there is no
 * session or the request fails, so the screen can fall back to the locally-known account id.
 */
object NativeProfile {
    data class Info(
        val name: String,
        val username: String,
        val number: String,
        val deviceName: String,
        val userId: String,
    )

    fun load(context: Context): Info? {
        val server = NativeServer.from(context) ?: return null
        val json = server.getJson("/api/v1/me") ?: return null
        val user = Json.map(json["user"]) ?: emptyMap()
        val device = Json.map(json["device"]) ?: emptyMap()
        return Info(
            name = firstNonBlank(Json.string(user["name"]), Json.string(user["displayName"])),
            username = Json.string(user["username"]) ?: "",
            number = firstNonBlank(Json.string(user["number"]), Json.string(user["accountNumber"])),
            deviceName = Json.string(device["name"]) ?: "",
            userId = RelaySession.read(context)?.userId ?: "",
        )
    }

    private fun firstNonBlank(vararg values: String?): String =
        values.firstOrNull { !it.isNullOrBlank() } ?: ""
}
