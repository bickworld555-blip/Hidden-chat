package io.github.bickworld555.hiddenchat

import android.content.Context
import java.io.File

/**
 * Item 6 native voice-note send: encrypts a recorded clip ([NativeVoiceRecorder]) with the per-file media scheme
 * ([NativeMediaCrypto.encrypt], the same HKDF→AES-GCM used for photos), uploads the ciphertext, and sends the
 * `voice:<id>:<seconds>:<once?>:<descriptor>` reference (src/voice.js voiceContent) sealed like any message — the 1:1
 * ratchet for a direct chat, the group Sender Keys for a "group:<id>" chat. The native bubble echoes it as a voice
 * note (kind "voice" + its length), and both the native ExoPlayer player and the web `<audio>` play the uploaded
 * OGG/Opus (or m4a) back.
 *
 * Mirrors [NativeMediaSend.sendPhoto]: native seal first, else the audited WebView send ([NativeUiBridge]) relays the
 * same already-uploaded ref with no re-upload. The audio bytes are passed in, so a test can feed a synthetic/silent
 * clip without opening the microphone.
 */
object NativeVoiceSend {
    /** Encrypt, upload and send the voice clip at [file] (its [mime], [seconds] long) to [chatId]. Blocking — off-thread. */
    fun sendVoice(context: Context, chatId: String, file: File, mime: String, seconds: Int, viewOnce: Boolean = false): Boolean {
        val bytes = try { file.readBytes() } catch (t: Throwable) { null } ?: return false
        if (bytes.isEmpty()) return false
        val server = NativeServer.from(context) ?: return false
        val sealed = try {
            NativeMediaCrypto.encrypt(bytes, mime)
        } catch (t: Throwable) {
            android.util.Log.w("NativeVoiceSend", "encrypt failed", t); return false
        }
        // Name the upload by the decrypted format so the recipient recovers the audio mime (src/voice.js voiceExtension):
        // OGG/Opus (API 29+) or m4a/AAC (older). The ref itself carries no filename, unlike a photo's emedia ref.
        val ext = if (mime.contains("ogg")) "ogg" else if (mime.contains("mp4")) "m4a" else "webm"
        val mediaId = server.uploadMedia(chatId, sealed.ciphertext, "voice.$ext") ?: return false
        // src/voice.js voiceContent: "voice:<id>:<seconds>:<once-or-empty>:<packed descriptor>" (no spoken language).
        val flag = if (viewOnce) "once" else ""
        val content = "voice:$mediaId:$seconds:$flag:${NativeMediaCrypto.packDescriptor(sealed.descriptor)}"
        val safeSeconds = seconds.coerceAtLeast(1)
        val sent = if (chatId.startsWith("group:"))
            NativeGroupSend.sendGroupMedia(context, chatId, content, null, null, "voice", safeSeconds)
        else NativeSend.sendMedia(context, chatId, content, null, null, "voice", safeSeconds)
        if (sent) return true
        NativeUiBridge.requestSendMedia(chatId, content, null)
        return true
    }
}
