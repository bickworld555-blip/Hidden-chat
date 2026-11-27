package io.github.bickworld555.hiddenchat

import io.github.bickworld555.hiddenchat.core.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * The pre-session HTTP the native onboarding needs: username availability, account creation and sign-in against the
 * public server (src/components/UsernameGate.jsx → /api/v1/auth/availability|register|login). There is NO session yet,
 * so this cannot use NativeServer (which needs a token); it talks to the default origin unauthenticated and carries the
 * client-version header the server requires. This performs NO cryptography — it returns the server's exact session
 * result, which the native UI hands verbatim to the audited WebView engine (App.jsx acceptSession) to set up E2E keys,
 * the device list and the session. Keeping the crypto in one audited owner is the whole point of this seam.
 */
object NativeAuthApi {
    // The web's ultimate origin fallback (src/api.js publicOrigin); the packaged app's API base is this server.
    const val DEFAULT_ORIGIN = "https://hiddenmessenger.com"

    private val client = OkHttpClient()
    private val jsonType = "application/json".toMediaType()

    /** A server reply: the HTTP status and the parsed body, plus the exact body text to hand to the web unchanged. */
    data class Reply(val status: Int, val body: Map<String, Any?>?, val raw: String)

    /** GET /api/v1/auth/availability?username= → { valid, available, reason }. Null body on a transport failure. */
    fun availability(username: String): Reply {
        val url = DEFAULT_ORIGIN + "/api/v1/auth/availability?username=" + java.net.URLEncoder.encode(username, "UTF-8")
        return send(Request.Builder().url(url).get())
    }

    /** POST /api/v1/auth/register { username, dob, password } → the session result (201) or an error body. */
    fun register(username: String, dob: String, password: String): Reply {
        val body = mapOf("username" to username, "dob" to dob, "password" to password)
        return send(Request.Builder().url(DEFAULT_ORIGIN + "/api/v1/auth/register").post(Json.stringify(body).toRequestBody(jsonType)))
    }

    /** POST /api/v1/auth/login { identity, password, pin? } → the session result, or 401 { twoStepRequired } / error. */
    fun login(identity: String, password: String, pin: String?): Reply {
        val body = HashMap<String, Any?>()
        body["identity"] = identity
        body["password"] = password
        if (!pin.isNullOrEmpty()) body["pin"] = pin
        return send(Request.Builder().url(DEFAULT_ORIGIN + "/api/v1/auth/login").post(Json.stringify(body).toRequestBody(jsonType)))
    }

    private fun send(builder: Request.Builder): Reply {
        val request = builder
            .header("Content-Type", "application/json")
            .header(ClientVersion.HEADER, ClientVersion.PROTOCOL.toString())
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string() ?: ""
                Reply(response.code, runCatching { Json.map(Json.parse(text)) }.getOrNull(), text)
            }
        } catch (failed: Exception) {
            Reply(0, null, "")
        }
    }
}
