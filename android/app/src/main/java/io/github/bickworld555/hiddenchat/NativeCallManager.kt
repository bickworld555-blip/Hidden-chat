package io.github.bickworld555.hiddenchat

import android.content.Context
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import io.github.bickworld555.hiddenchat.call.NativeCall
import io.github.bickworld555.hiddenchat.call.NativeCallSignaling
import io.github.bickworld555.hiddenchat.core.Json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.util.UUID

/**
 * The fully-native call brain: it owns one live [NativeCall] (the libwebrtc media engine) and drives it straight from
 * the foreground socket's `call:signal` frames ([NativeForegroundSocket]), with NO WebView involvement — the native
 * call screen ([ui.NativeCallScreen]) observes [state] and the Calls tab / conversation place calls through it.
 *
 * Wire format matches src/callEngine.js so a native caller interops with a WebView callee and vice versa: the socket
 * carries `{ type:'call:signal', targetId, callId, mode, signalId, signal }`, where `signal` is an `offer`/`answer`
 * ({type,sdp}), an `ice` ({type,candidate:{candidate,sdpMid,sdpMLineIndex}}), a `ringing`, or an `end` ({type,reason}).
 * An `offer` for a new callId is the incoming-ring trigger (App.jsx does the same).
 *
 * Gated behind the default-off `hm_native_calls/enabled` pref: [NativeForegroundSocket] only routes `call:signal` here
 * when [enabled], so with the flag off every call still goes to the WebView engine exactly as before. One call at a
 * time (busy → the crossing caller is told `end/busy`). Advanced perfect-negotiation cases (glare/rollback, mid-call
 * renegotiation, ICE-restart on a network switch), call-history records, and background/locked Telecom ring remain the
 * WebView path's job; this covers the foreground voice/video call: ring, accept, decline, in-call controls.
 */
object NativeCallManager {
    enum class Status { OUTGOING, INCOMING, CONNECTING, ACTIVE, ENDED }

    data class CallUi(
        val callId: String,
        val peerId: String,
        val peerName: String,
        val peerAvatar: String,
        val video: Boolean,
        val incoming: Boolean,
        val status: Status,
        val muted: Boolean = false,
        val speaker: Boolean = false,
        val cameraOff: Boolean = false,
        val remoteVideo: Boolean = false,
        val startedAtMs: Long = 0L,
        val endedReason: String? = null,
    )

    private val _state = MutableStateFlow<CallUi?>(null)
    val state: StateFlow<CallUi?> = _state

    @Volatile private var call: NativeCall? = null
    @Volatile private var pendingOffer: String? = null
    @Volatile private var appCtx: Context? = null
    @Volatile private var ringtone: Ringtone? = null

    /** Whether the native call path is on (gated; default off). NFS routes `call:signal` here only when true. */
    fun enabled(context: Context): Boolean =
        context.getSharedPreferences("hm_native_calls", Context.MODE_PRIVATE).getBoolean("enabled", false)

    /** The live native call, for the call screen to bind its video renderers to (null when there is no call). */
    fun liveCall(): NativeCall? = call

    private fun update(block: (CallUi) -> CallUi) {
        val cur = _state.value ?: return
        _state.value = block(cur)
    }

    // ---------------------------------------------------------------- outgoing
    /** Place an outgoing voice/video call: build the native call, make the offer, put it on the wire. */
    fun startOutgoing(context: Context, peerId: String, peerName: String, peerAvatar: String, video: Boolean) {
        if (peerId.isBlank() || _state.value != null) return
        val ctx = context.applicationContext
        appCtx = ctx
        val callId = UUID.randomUUID().toString()
        _state.value = CallUi(callId, peerId, peerName, peerAvatar, video, incoming = false, status = Status.OUTGOING, speaker = video)
        try { CallAudio.startRingback() } catch (ignored: Throwable) { /* tone is best-effort */ }
        Thread({
            val servers = NativeCallBridge.iceServers(ctx)
            val c = NativeCall(ctx, servers, sink(ctx, callId, peerId, video), video)
            call = c
            c.createOffer()
        }, "native-call-out").start()
    }

    // ---------------------------------------------------------------- incoming routing (from NFS)
    /** Route a `call:signal` frame received on the native socket. Called by NFS only when [enabled]. */
    fun onSignal(context: Context, event: Map<String, Any?>) {
        val ctx = context.applicationContext
        appCtx = ctx
        val callId = Json.string(event["callId"]) ?: return
        val from = Json.string(event["from"]) ?: return
        val mode = Json.string(event["mode"]) ?: "audio"
        val signal = Json.map(event["signal"]) ?: return
        val cur = _state.value
        when (Json.string(signal["type"])) {
            "offer" -> {
                if (cur != null && cur.callId != callId) {
                    // Already on another call: tell the crossing caller we're busy (App.jsx does the same).
                    sendSignal(callId, from, mode, JSONObject().put("type", "end").put("reason", "busy"))
                    return
                }
                if (cur != null) return // a repeat of the offer we're already ringing on
                val video = mode == "video"
                val fromUser = Json.map(event["fromUser"])
                val name = Json.string(fromUser?.get("name"))?.takeIf { it.isNotBlank() }
                    ?: Json.string(fromUser?.get("username")) ?: from
                pendingOffer = Json.string(signal["sdp"])
                _state.value = CallUi(callId, from, name, Json.string(fromUser?.get("avatar")) ?: "", video, incoming = true, status = Status.INCOMING)
                startRinging(ctx)
                sendSignal(callId, from, mode, JSONObject().put("type", "ringing"))
            }
            "answer" -> {
                if (cur?.callId != callId) return
                val sdp = Json.string(signal["sdp"]) ?: return
                update { it.copy(status = Status.CONNECTING) }
                call?.acceptAnswer(sdp)
            }
            "ice" -> {
                if (cur?.callId != callId) return
                val cand = Json.map(signal["candidate"]) ?: return
                val c = Json.string(cand["candidate"]) ?: return
                call?.addRemoteIceCandidate(Json.string(cand["sdpMid"]), (Json.safeInteger(cand["sdpMLineIndex"]) ?: 0L).toInt(), c)
            }
            "ringing" -> if (cur?.callId == callId && cur.status == Status.OUTGOING) { /* caller already shows "Ringing" */ }
            "end" -> if (cur?.callId == callId) closeLocal(Json.string(signal["reason"]) ?: "ended")
            else -> { /* media/video-request/reaction renegotiation not handled natively yet */ }
        }
    }

    // ---------------------------------------------------------------- user actions
    /** Accept an incoming call: apply the stored offer and answer it. */
    fun accept(context: Context) {
        val cur = _state.value ?: return
        if (!cur.incoming || cur.status != Status.INCOMING) return
        val ctx = context.applicationContext
        val offer = pendingOffer ?: return
        stopRinging()
        update { it.copy(status = Status.CONNECTING) }
        Thread({
            val servers = NativeCallBridge.iceServers(ctx)
            val c = NativeCall(ctx, servers, sink(ctx, cur.callId, cur.peerId, cur.video), cur.video)
            call = c
            c.acceptOffer(offer)
        }, "native-call-accept").start()
    }

    /** Decline an incoming call before answering. */
    fun decline() {
        val cur = _state.value ?: return
        sendSignal(cur.callId, cur.peerId, if (cur.video) "video" else "audio", JSONObject().put("type", "end").put("reason", "declined"))
        closeLocal("declined")
    }

    /** Hang up / cancel a call (outgoing, ringing, or in progress). */
    fun hangUp() {
        val cur = _state.value ?: return
        sendSignal(cur.callId, cur.peerId, if (cur.video) "video" else "audio", JSONObject().put("type", "end").put("reason", "hangup"))
        closeLocal("ended")
    }

    fun toggleMute() {
        val cur = _state.value ?: return
        val muted = !cur.muted
        call?.setMicrophoneEnabled(!muted)
        update { it.copy(muted = muted) }
    }

    fun toggleSpeaker() {
        val cur = _state.value ?: return
        val on = !cur.speaker
        appCtx?.let { try { CallAudio.setSpeaker(it, on) } catch (ignored: Throwable) { /* route stays */ } }
        update { it.copy(speaker = on) }
    }

    fun toggleCamera() {
        val cur = _state.value ?: return
        val off = !cur.cameraOff
        call?.setCameraEnabled(!off)
        update { it.copy(cameraOff = off) }
    }

    fun switchCamera() { call?.switchCamera {} }

    /** Clear the ENDED state once the screen has shown "Call ended" briefly (the UI calls this). */
    fun dismiss() { if (_state.value?.status == Status.ENDED) _state.value = null }

    // ---------------------------------------------------------------- internals
    private fun closeLocal(reason: String) {
        stopRinging()
        val c = call
        call = null
        pendingOffer = null
        try { c?.close() } catch (ignored: Throwable) { /* already gone */ }
        try { CallAudio.stopRingback() } catch (ignored: Throwable) { /* nothing playing */ }
        appCtx?.let { try { CallAudio.stop(it) } catch (ignored: Throwable) { /* already released */ } }
        val cur = _state.value ?: return
        _state.value = cur.copy(status = Status.ENDED, endedReason = reason)
    }

    private fun sink(ctx: Context, callId: String, peerId: String, video: Boolean) = object : NativeCallSignaling {
        override fun onLocalDescription(type: String, sdp: String) =
            sendSignal(callId, peerId, if (video) "video" else "audio", JSONObject().put("type", type).put("sdp", sdp))

        override fun onLocalIceCandidate(sdpMid: String?, sdpMLineIndex: Int, candidate: String) {
            val cand = JSONObject().put("candidate", candidate).put("sdpMid", sdpMid).put("sdpMLineIndex", sdpMLineIndex)
            sendSignal(callId, peerId, if (video) "video" else "audio", JSONObject().put("type", "ice").put("candidate", cand))
        }

        override fun onConnected() {
            try { CallAudio.stopRingback() } catch (ignored: Throwable) { /* nothing playing */ }
            try { CallAudio.start(ctx, video) } catch (ignored: Throwable) { /* route stays */ }
            update { it.copy(status = Status.ACTIVE, startedAtMs = if (it.startedAtMs == 0L) System.currentTimeMillis() else it.startedAtMs) }
        }

        override fun onClosed(reason: String) = closeLocal(reason)
        override fun onRemoteAudio() { /* the native ADM plays remote audio itself */ }
        override fun onRemoteVideo() = update { it.copy(remoteVideo = true) }
    }

    private fun sendSignal(callId: String, targetId: String, mode: String, signal: JSONObject) {
        val frame = JSONObject()
            .put("type", "call:signal")
            .put("targetId", targetId)
            .put("callId", callId)
            .put("mode", mode)
            .put("signalId", UUID.randomUUID().toString())
            .put("signal", signal)
        NativeForegroundSocket.sendRawFrame(frame.toString())
    }

    // Incoming ringtone + a gentle vibration until the call is answered, declined, or cancelled.
    private fun startRinging(context: Context) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(context, uri)?.apply {
                @Suppress("DEPRECATION")
                streamType = AudioManager.STREAM_RING
                play()
            }
        } catch (ignored: Throwable) { /* silent ring is still usable */ }
        try {
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 800), 0))
        } catch (ignored: Throwable) { /* vibration is best-effort */ }
    }

    private fun stopRinging() {
        try { ringtone?.stop() } catch (ignored: Throwable) { /* already stopped */ }
        ringtone = null
        appCtx?.let {
            try { (it.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.cancel() } catch (ignored: Throwable) { /* none */ }
        }
    }
}
