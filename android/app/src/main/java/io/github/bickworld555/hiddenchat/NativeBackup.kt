package io.github.bickworld555.hiddenchat

import android.content.Context
import android.util.Base64
import io.github.bickworld555.hiddenchat.core.store.NativeStore
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Native chat backup / restore / export (migration W1–W3) — a byte-compatible port of the web backup (src/backup.js):
 * everything in the file is encrypted on this device with a key derived from a password only the user knows
 * (PBKDF2-SHA-256, 600,000 rounds → AES-256-GCM); the server never sees the file or the password. The file is the same
 * `.hmbackup` JSON the web makes/reads (header + ciphertext, the header bound as AES-GCM additional data), so a native
 * backup restores on the web and vice versa. No backend involvement — the file is written/read through the Storage
 * Access Framework by the caller; this object only seals/opens and gathers/merges the local history.
 */
object NativeBackup {
    const val MIN_PASSWORD_LENGTH = 8
    private const val FORMAT = "hidden-messenger-backup"
    private const val VERSION = 1
    private const val ROUNDS = 600_000

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)

    private fun deriveKey(password: String, salt: ByteArray, rounds: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(PBEKeySpec(password.toCharArray(), salt, rounds, 256)).encoded
        return SecretKeySpec(keyBytes, "AES")
    }

    // The header JSON is built MANUALLY so its bytes match the web's JSON.stringify(header) exactly — it is the AES-GCM
    // additional authenticated data, so a single differing byte fails the cross-platform open. Key order: format,
    // version, kdf{name,rounds,salt}, cipher{name,iv}; no spaces (like JSON.stringify).
    private fun headerJson(saltB64: String, ivB64: String): String =
        "{\"format\":\"$FORMAT\",\"version\":$VERSION," +
            "\"kdf\":{\"name\":\"PBKDF2-SHA-256\",\"rounds\":$ROUNDS,\"salt\":\"$saltB64\"}," +
            "\"cipher\":{\"name\":\"AES-256-GCM\",\"iv\":\"$ivB64\"}}"

    /** Encrypt [dataJson] (the backup JSON) with [password]; returns the `.hmbackup` file text. Throws on a short password. */
    fun seal(dataJson: String, password: String): String {
        require(password.length >= MIN_PASSWORD_LENGTH) { "Use a password of at least $MIN_PASSWORD_LENGTH characters." }
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val header = headerJson(b64(salt), b64(iv))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt, ROUNDS), GCMParameterSpec(128, iv))
        cipher.updateAAD(header.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(dataJson.toByteArray(Charsets.UTF_8))
        // Append "data" to the SAME header text so the file is header + data, exactly like the web.
        return header.removeSuffix("}") + ",\"data\":\"" + b64(ciphertext) + "\"}"
    }

    /** Open a `.hmbackup` file's [text] with [password]; returns the decrypted backup JSON, or throws a readable error. */
    fun open(text: String, password: String): String {
        val file = try { JSONObject(text) } catch (failed: Throwable) { throw IllegalArgumentException("This is not a Hidden Messenger backup file.") }
        if (file.optString("format") != FORMAT || !file.has("data")) throw IllegalArgumentException("This is not a Hidden Messenger backup file.")
        if (file.optInt("version", 1) > VERSION) throw IllegalArgumentException("This backup was made by a newer version of Hidden Messenger. Update the app first.")
        val rounds = file.getJSONObject("kdf").optInt("rounds")
        if (rounds < 100_000 || rounds > 10_000_000) throw IllegalArgumentException("This backup file is damaged.")
        val saltB64 = file.getJSONObject("kdf").getString("salt")
        val ivB64 = file.getJSONObject("cipher").getString("iv")
        // Rebuild the header bytes from the file's own values so the AAD matches what sealed it (web or native).
        val header = headerJson(saltB64, ivB64)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, unb64(saltB64), rounds), GCMParameterSpec(128, unb64(ivB64)))
            cipher.updateAAD(header.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(unb64(file.getString("data"))), Charsets.UTF_8)
        } catch (failed: Throwable) {
            throw IllegalArgumentException("Wrong password, or the backup file is damaged.")
        }
    }

    /** Gather this device's local history into the backup JSON (src/backup.js buildBackupData shape). */
    fun buildData(context: Context): String {
        val store = NativeStore.get(context)
        val session = RelaySession.read(context)
        val chats = store?.chats() ?: emptyList()
        val contacts = store?.contacts() ?: emptyList()

        val account = JSONObject().put("id", session?.userId ?: JSONObject.NULL).put("username", JSONObject.NULL).put("name", JSONObject.NULL)
        val chatsArr = JSONArray()
        // Direct chats + contacts, deduped by id (a backup chat is {id, username, name, initials, color, saved}).
        val seen = HashSet<String>()
        for (c in chats) if (!c.id.startsWith("group:") && seen.add(c.id)) {
            chatsArr.put(JSONObject().put("id", c.id).put("name", c.name).put("username", JSONObject.NULL).put("saved", true))
        }
        for (c in contacts) if (seen.add(c.id)) {
            chatsArr.put(JSONObject().put("id", c.id).put("name", c.name).put("username", JSONObject.NULL).put("saved", true))
        }

        val messages = JSONObject()
        val me = session?.userId ?: ""
        for (c in chats) {
            val arr = JSONArray()
            for (m in store?.messages(c.id) ?: emptyList()) {
                val obj = JSONObject()
                    .put("id", m.id)
                    .put("timestamp", java.time.Instant.ofEpochMilli(m.ts).toString())
                    .put("senderId", if (m.mine) me else c.id.removePrefix("group:"))
                    .put("content", m.text)
                if (m.edited) obj.put("editedAt", java.time.Instant.ofEpochMilli(m.ts).toString())
                if (m.deleted) obj.put("deleted", true)
                arr.put(obj)
            }
            if (arr.length() > 0) messages.put(c.id, arr)
        }

        return JSONObject()
            .put("kind", "chats")
            .put("createdAt", java.time.Instant.now().toString())
            .put("account", account)
            .put("chats", chatsArr)
            .put("messages", messages)
            .put("callLogs", JSONArray())
            .put("preferences", JSONObject())
            .put("groups", JSONArray())
            .toString()
    }

    /** Validate + merge a decrypted backup into the local store (adds missing messages; never overwrites). Returns
     *  (addedChats, addedMessages). Throws a readable error for a damaged backup or the wrong account. */
    fun restore(context: Context, dataJson: String): Pair<Int, Int> {
        val store = NativeStore.get(context) ?: return 0 to 0
        val data = try { JSONObject(dataJson) } catch (failed: Throwable) { throw IllegalArgumentException("This backup file is damaged.") }
        if (data.optString("kind") != "chats" || !data.has("messages") || !data.has("chats")) throw IllegalArgumentException("This backup file is damaged.")
        val me = RelaySession.read(context)?.userId
        val backupAccount = data.optJSONObject("account")?.optString("id")?.takeIf { it.isNotEmpty() && it != "null" }
        if (backupAccount != null && me != null && backupAccount != me) {
            throw IllegalArgumentException("This backup belongs to another account. Sign in to that account to restore it.")
        }

        var addedMessages = 0
        val messages = data.getJSONObject("messages")
        for (chatId in messages.keys()) {
            val list = messages.optJSONArray(chatId) ?: continue
            for (i in 0 until list.length()) {
                val m = list.optJSONObject(i) ?: continue
                val id = m.optString("id").takeIf { it.isNotEmpty() } ?: continue
                if (store.messageTextById(id) != null) continue // already here — never overwrite
                val ts = runCatching { java.time.Instant.parse(m.optString("timestamp")).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
                val mine = m.optString("senderId") == me
                val text = m.optString("content")
                store.addMessage(chatId, id, mine, text, nowLabel(ts), ts)
                if (m.optBoolean("deleted")) store.markDeleted(id)
                addedMessages++
            }
        }

        // Add any chat rows the local list doesn't have yet, so the restored messages surface in a chat.
        var addedChats = 0
        val existing = store.chats()
        val have = existing.map { it.id }.toHashSet()
        val toAdd = ArrayList<io.github.bickworld555.hiddenchat.core.store.ChatRecord>()
        val chatsArr = data.getJSONArray("chats")
        for (i in 0 until chatsArr.length()) {
            val c = chatsArr.optJSONObject(i) ?: continue
            val id = c.optString("id").takeIf { it.isNotEmpty() } ?: continue
            if (have.add(id)) { toAdd.add(io.github.bickworld555.hiddenchat.core.store.ChatRecord(id, c.optString("name", id), "", "", 0, "")); addedChats++ }
        }
        if (toAdd.isNotEmpty()) store.saveChats(existing + toAdd)
        return addedChats to addedMessages
    }

    /** A WhatsApp-style readable .txt of one chat (src/backup.js exportChatText). [nameFor] resolves a sender id. */
    fun exportChatText(context: Context, chatId: String, title: String, nameFor: (String) -> String): String {
        val store = NativeStore.get(context)
        val lines = StringBuilder()
        lines.append("Chat with ").append(title).append('\n')
        lines.append("Exported from Hidden Messenger on ").append(stamp(System.currentTimeMillis())).append("\n\n")
        for (m in store?.messages(chatId) ?: emptyList()) {
            if (m.deleted) continue
            // The export picker lists direct chats, so a message is either mine ("You") or the peer's.
            val who = if (m.mine) "You" else nameFor(chatId.removePrefix("group:"))
            val body = if (m.text.isNotEmpty()) m.text else MessagePreview.of(m.mediaSource.ifEmpty { m.mediaKind })
            lines.append(stamp(m.ts)).append(" - ").append(who).append(": ").append(body)
            if (m.edited) lines.append(" <This message was edited>")
            lines.append('\n')
        }
        return lines.toString()
    }

    // "dd/mm/yyyy, hh:mm" — the same stamp the web export uses.
    private fun stamp(ts: Long): String =
        java.text.SimpleDateFormat("dd/MM/yyyy, HH:mm", java.util.Locale.US).format(java.util.Date(ts))

    private fun nowLabel(ts: Long): String =
        java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date(ts)).lowercase(java.util.Locale.US)
}
