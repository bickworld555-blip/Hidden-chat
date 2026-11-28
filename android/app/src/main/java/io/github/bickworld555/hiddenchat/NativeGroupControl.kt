package io.github.bickworld555.hiddenchat

import android.content.Context
import io.github.bickworld555.hiddenchat.core.Json
import io.github.bickworld555.hiddenchat.core.store.NativeStore

/**
 * Applies a received GROUP CONTROL to the native store. A group reaction/edit/delete that travels end-to-end (not
 * through a server endpoint) arrives as a normal group message whose DECRYPTED content is `ctl:{op,t,g,at,e?,c?}`
 * (src/e2e/lifecycle.js controlContent). [NativeForegroundSocket] spots the `ctl:` prefix on a decrypted group message,
 * applies it here instead of rendering it as a bubble, and still acknowledges it.
 *
 * Native group reactions are sent this way ([NativeGroupSend.sendGroupReaction]); group edits/deletes native-SEND use
 * the server endpoints, but a control still applies them so this device matches a WebView member that sent one over
 * XMPP. The authorship/window rules are enforced by the server (for endpoint changes) and by the web senders; this
 * device applies what the sealed, authenticated control says, exactly like the web's applyGroupControl.
 */
object NativeGroupControl {
    private val OPS = setOf("react", "edit", "delete", "played")

    data class Control(val op: String, val target: String, val groupId: String, val at: Long, val emoji: String?, val text: String?)

    /** Parse a decrypted `ctl:…` group control; null for anything that is not a well-formed GROUP control. */
    fun parse(content: String?): Control? {
        if (content == null || !content.startsWith("ctl:")) return null
        val map = runCatching { Json.map(Json.parse(content.substring(4))) }.getOrNull() ?: return null
        val op = Json.string(map["op"])?.takeIf { it in OPS } ?: return null
        val target = Json.string(map["t"]) ?: return null
        val groupId = Json.string(map["g"]) ?: return null   // a GROUP control names its group ("g"); a direct one names "p"
        val at = Json.safeInteger(map["at"]) ?: return null
        return Control(op, target, groupId, at, Json.string(map["e"]), Json.string(map["c"]))
    }

    /** Whether [content] is a group control (so the caller does not render it as a message). */
    fun isGroupControl(content: String?): Boolean = parse(content) != null

    /** Apply a decrypted group control from [senderId] to this device's copy of the target message. */
    fun apply(context: Context, senderId: String, content: String?): Boolean {
        val control = parse(content) ?: return false
        val store = NativeStore.get(context) ?: return false
        when (control.op) {
            // Per member, the latest reaction wins (addReaction replaces this user's prior one); null/empty removes it.
            "react" -> store.addReaction(control.target, senderId, control.emoji?.takeIf { it.isNotEmpty() })
            "edit" -> control.text?.takeIf { it.isNotBlank() }?.let { store.editMessageText(control.target, MessagePreview.of(it)) }
            "delete" -> store.markDeleted(control.target)
            "played" -> { /* voice-note "played" is not shown in the native group UI yet */ }
        }
        return true
    }
}
