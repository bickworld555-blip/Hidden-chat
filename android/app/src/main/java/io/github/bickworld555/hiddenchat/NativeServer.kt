package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json
import io.github.bickworld555.hiddenchat.core.NativeTransport
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Authenticated JSON GET/PUT to the account's server for the native end-to-end path (key publish, device list; the
 * relay.fetch socket connects separately). Origin and token come from the session (RelaySession), which also fixes
 * the device id the server ties published keys to. In the app package so it can read the (package-private) session.
 */
class NativeServer private constructor(private val origin: String, private val token: String) : NativeTransport {
    private val client = OkHttpClient()
    private val jsonType = "application/json".toMediaType()

    override fun getJson(path: String): Map<String, Any?>? =
        request(Request.Builder().url(origin + path).get())

    override fun putJson(path: String, body: Map<String, Any?>): Map<String, Any?>? =
        request(Request.Builder().url(origin + path).put(Json.stringify(body).toRequestBody(jsonType)))

    /** A JSON PATCH (e.g. updating the display name at /api/v1/me); returns the parsed JSON response or null. */
    fun patchJson(path: String, body: Map<String, Any?>): Map<String, Any?>? =
        request(Request.Builder().url(origin + path).patch(Json.stringify(body).toRequestBody(jsonType)))

    /**
     * A PUT whose body is raw bytes (e.g. the profile photo at /api/v1/me/avatar, which takes the image bytes with the
     * image's own Content-Type, not JSON); returns the parsed JSON response or null. Mirrors the web avatar.js PUT.
     */
    fun putBytes(path: String, bytes: ByteArray, contentType: String): Map<String, Any?>? {
        val media = (contentType.ifBlank { "application/octet-stream" }).toMediaType()
        val request = Request.Builder().url(origin + path).put(bytes.toRequestBody(media))
            .header("Authorization", "Bearer $token")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) null else Json.map(Json.parse(body.string()))
            }
        } catch (failed: Exception) {
            null
        }
    }

    /** A JSON POST (e.g. /api/v1/queue/ack), used by the native background group fetch. */
    fun postJson(path: String, body: Map<String, Any?>): Map<String, Any?>? =
        request(Request.Builder().url(origin + path).post(Json.stringify(body).toRequestBody(jsonType)))

    /** A JSON POST whose success is judged by HTTP STATUS, not a body (e.g. /api/v1/users/<id>/report returns 2xx with
     *  an empty body — like the web's `response.ok` check). Returns the HTTP status, or 0 on failure. */
    fun postStatus(path: String, body: Map<String, Any?>): Int {
        val request = Request.Builder().url(origin + path).post(Json.stringify(body).toRequestBody(jsonType))
            .header("Authorization", "Bearer $token")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .build()
        return try {
            client.newCall(request).execute().use { it.code }
        } catch (failed: Exception) {
            0
        }
    }

    /** A GET whose body is raw bytes (e.g. an attachment's ciphertext at /api/v1/media/<id>), or null on failure. */
    fun getBytes(path: String): ByteArray? {
        val request = Request.Builder().url(origin + path).get()
            .header("Authorization", "Bearer $token")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) null else body.bytes()
            }
        } catch (failed: Exception) {
            null
        }
    }

    /** A POST with an empty body whose RESPONSE is raw bytes (the view-once consume: POST /messages/:id/view-once
     *  returns the media once, then the server removes it). Null on any failure (incl. 410 already-consumed). */
    fun postForBytes(path: String): ByteArray? {
        val request = Request.Builder().url(origin + path)
            .post(ByteArray(0).toRequestBody(null))
            .header("Authorization", "Bearer $token")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) null else body.bytes()
            }
        } catch (failed: Exception) {
            null
        }
    }

    /** A GET whose body is a JSON array (e.g. a group's message history), not an object. */
    fun getArray(path: String): List<Any?>? {
        val request = Request.Builder().url(origin + path).get()
            .header("Authorization", "Bearer $token")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) null else Json.list(Json.parse(body.string()))
            }
        } catch (failed: Exception) {
            null
        }
    }

    /**
     * Uploads an already-encrypted attachment in one request (mirrors upload.js singleAttempt, encrypted path): POST
     * the ciphertext to /api/v1/media for one direct chat, under the neutral name "encrypted.bin". Returns the server's
     * media id, or null on failure. Photos fit a single request; chunked/direct-bucket uploads are not needed here.
     */
    // [filename] names the DECRYPTED content for the server's content-type (the extension drives it): an attachment
    // carries its name in the ref so this stays "encrypted.bin", but a voice note has no name in its ref, so the caller
    // passes "voice.ogg"/"voice.m4a" so the recipient recovers the right audio mime (src/voice.js voiceMimeFromDisposition).
    fun uploadMedia(target: String, ciphertext: ByteArray, filename: String = "encrypted.bin"): String? {
        val octet = "application/octet-stream".toMediaType()
        // The media endpoint takes SEPARATE receiverId / groupId query params (server attachmentTarget): a group chat
        // ("group:<id>") uploads with groupId=<bare id>, a direct chat with receiverId=<userId>. Passing a group id as
        // receiverId matches no user → 400, and the later group-message POST then refuses the un-owned attachment.
        val query = if (target.startsWith("group:")) "groupId=" + java.net.URLEncoder.encode(target.removePrefix("group:"), "UTF-8")
        else "receiverId=" + java.net.URLEncoder.encode(target, "UTF-8")
        val url = "$origin/api/v1/media?$query"
        val request = Request.Builder().url(url)
            .post(ciphertext.toRequestBody(octet))
            .header("Authorization", "Bearer $token")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .header("X-File-Name", java.net.URLEncoder.encode(filename, "UTF-8"))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) null else Json.string(Json.map(Json.parse(body.string()))?.get("id"))
            }
        } catch (failed: Exception) {
            null
        }
    }

    /** A DELETE (e.g. revoking a linked device at /api/v1/me/sessions/<id>). Returns the HTTP status, or 0 on failure. */
    fun deletePath(path: String): Int {
        val request = Request.Builder().url(origin + path).delete()
            .header("Authorization", "Bearer $token")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .build()
        return try {
            client.newCall(request).execute().use { it.code }
        } catch (failed: Exception) {
            0
        }
    }

    /** A PUT with an empty body (e.g. blocking a contact at /api/v1/blocks/<id>). Returns the HTTP status, or 0 on failure. */
    fun putPath(path: String): Int {
        val request = Request.Builder().url(origin + path).put(ByteArray(0).toRequestBody(null))
            .header("Authorization", "Bearer $token")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .build()
        return try {
            client.newCall(request).execute().use { it.code }
        } catch (failed: Exception) {
            0
        }
    }

    private fun request(builder: Request.Builder): Map<String, Any?>? {
        val request = builder
            .header("Authorization", "Bearer $token")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) null else Json.map(Json.parse(body.string()))
            }
        } catch (failed: Exception) {
            null
        }
    }

    companion object {
        /** The transport for the current session, or null when signed out. */
        fun from(context: Context): NativeServer? {
            val session = RelaySession.read(context) ?: return null
            val origin = session.origin ?: return null
            val token = session.token ?: return null
            return NativeServer(origin, token)
        }
    }
}
