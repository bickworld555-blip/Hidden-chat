package io.github.bickworld555.hiddenchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.bickworld555.hiddenchat.NativeCallManager
import io.github.bickworld555.hiddenchat.NativeCallManager.Status
import io.github.bickworld555.hiddenchat.call.WebrtcEngine
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

private val CallBg = Color(0xFF0B141B)
private val CallInk = Color(0xFFE9EEF2)
private val CallSub = Color(0xFF9FB0BD)
private val Accept = Color(0xFF28C76F)
private val Hang = Color(0xFFEA3B52)
private val CtlBg = Color(0x22FFFFFF)
private val CtlActive = Color(0xFFE9EEF2)

/**
 * The native in-app call screen — a full-bleed overlay driven entirely by [NativeCallManager.state] (no WebView). It
 * renders the three phases: an incoming ring (Accept / Decline), an outgoing "Calling…/Ringing…", and the in-call
 * screen (peer, a running timer, and mute / speaker / camera / flip / hang-up controls). For a video call the remote
 * picture fills the screen with the local preview in a corner, both bound to the live native WebRTC tracks.
 */
@Composable
fun NativeCallScreen(state: NativeCallManager.CallUi, onAccept: () -> Unit) {
    val ended = state.status == Status.ENDED
    // When the call ends, show "Call ended" briefly, then clear so the overlay goes away.
    if (ended) {
        LaunchedDismiss()
    }

    Box(modifier = Modifier.fillMaxSize().background(CallBg)) {
        // Video backdrop (remote full-bleed + local corner) for an active/connecting video call.
        if (state.video && !ended && (state.status == Status.ACTIVE || state.status == Status.CONNECTING)) {
            VideoStage(remoteVisible = state.remoteVideo, localVisible = !state.cameraOff)
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(72.dp))
            // Peer identity + status line. Hidden behind the remote picture once a video call is live.
            if (!(state.video && state.status == Status.ACTIVE && state.remoteVideo)) {
                ContactAvatar(state.peerName, state.peerAvatar, size = 112)
                Spacer(Modifier.height(20.dp))
                Text(
                    state.peerName, color = CallInk, fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(statusLine(state), color = CallSub, fontSize = 15.sp, textAlign = TextAlign.Center)
            }

            Spacer(Modifier.weight(1f))

            when {
                ended -> ControlRow { RoundButton(Icons.Filled.CallEnd, "Ended", Hang, enabled = false) {} }
                state.incoming && state.status == Status.INCOMING -> {
                    // Incoming: Decline (left) + Accept (right).
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 48.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LabelledButton(Icons.Filled.CallEnd, "Decline", Hang) { NativeCallManager.decline() }
                        LabelledButton(if (state.video) Icons.Filled.Videocam else Icons.Outlined.Call, "Accept", Accept, onAccept)
                    }
                }
                else -> {
                    // Outgoing or in-call: the control cluster + hang up.
                    if (state.status == Status.ACTIVE || state.status == Status.CONNECTING || !state.incoming) {
                        ControlRow {
                            RoundButton(if (state.muted) Icons.Filled.MicOff else Icons.Filled.Mic, "Mute", if (state.muted) CtlActive else CtlBg, active = state.muted) { NativeCallManager.toggleMute() }
                            RoundButton(Icons.Filled.VolumeUp, "Speaker", if (state.speaker) CtlActive else CtlBg, active = state.speaker) { NativeCallManager.toggleSpeaker() }
                            if (state.video) {
                                RoundButton(if (state.cameraOff) Icons.Filled.VideocamOff else Icons.Filled.Videocam, "Camera", if (state.cameraOff) CtlActive else CtlBg, active = state.cameraOff) { NativeCallManager.toggleCamera() }
                                RoundButton(Icons.Filled.Cameraswitch, "Flip", CtlBg) { NativeCallManager.switchCamera() }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                    Box(modifier = Modifier.padding(bottom = 48.dp)) {
                        LabelledButton(Icons.Filled.CallEnd, "End", Hang) { NativeCallManager.hangUp() }
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchedDismiss() {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        delay(1500)
        NativeCallManager.dismiss()
    }
}

/** The status line under the peer name: "Ringing…", "Connecting…", the running timer, or an end reason. */
@Composable
private fun statusLine(state: NativeCallManager.CallUi): String = when (state.status) {
    Status.INCOMING -> if (state.video) "Incoming video call" else "Incoming voice call"
    Status.OUTGOING -> "Ringing…"
    Status.CONNECTING -> "Connecting…"
    Status.ACTIVE -> if (state.startedAtMs > 0L) timer(state.startedAtMs) else "Connected"
    Status.ENDED -> endLabel(state.endedReason)
}

private fun endLabel(reason: String?): String = when (reason) {
    "declined" -> "Call declined"
    "busy" -> "Busy"
    "failed", "disconnected" -> "Call failed"
    else -> "Call ended"
}

/** A once-a-second ticking "M:SS" / "H:MM:SS" since the call connected. */
@Composable
private fun timer(startedAtMs: Long): String {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(startedAtMs) {
        while (true) { now = System.currentTimeMillis(); delay(1000) }
    }
    val total = ((now - startedAtMs) / 1000).coerceAtLeast(0)
    val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun ControlRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** A 64dp round in-call control with a small caption below. */
@Composable
private fun RoundButton(icon: ImageVector, label: String, bg: Color, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier.size(60.dp).clip(CircleShape).background(bg)
                .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (active) CallBg else CallInk, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, color = CallSub, fontSize = 12.sp)
    }
}

/** A 72dp primary action (Accept / Decline / End) with a caption. */
@Composable
private fun LabelledButton(icon: ImageVector, label: String, bg: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier.size(72.dp).clip(CircleShape).background(bg).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(label, color = CallSub, fontSize = 13.sp)
    }
}

/**
 * The video surfaces for a native video call: the remote picture fills the screen and the local camera preview sits in
 * a corner. Both are libwebrtc GL [SurfaceViewRenderer]s, created/initialised here and released on dispose, bound to
 * the live [NativeCallManager.liveCall] tracks.
 */
@Composable
private fun VideoStage(remoteVisible: Boolean, localVisible: Boolean) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (remoteVisible) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).apply {
                        init(WebrtcEngine.eglBase.eglBaseContext, null)
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                        setEnableHardwareScaler(true)
                        NativeCallManager.liveCall()?.remoteVideoSink = this
                    }
                },
                onRelease = { view ->
                    runCatching { NativeCallManager.liveCall()?.remoteVideoSink = null }
                    runCatching { view.release() }
                },
            )
        }
        if (localVisible) {
            Box(modifier = Modifier.align(Alignment.TopEnd).padding(16.dp).size(110.dp, 150.dp).clip(RoundedCornerShape(12.dp))) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        SurfaceViewRenderer(ctx).apply {
                            init(WebrtcEngine.eglBase.eglBaseContext, null)
                            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                            setZOrderMediaOverlay(true)
                            setMirror(true)
                            runCatching { NativeCallManager.liveCall()?.localVideoTrack()?.addSink(this) }
                        }
                    },
                    onRelease = { view ->
                        runCatching { NativeCallManager.liveCall()?.localVideoTrack()?.removeSink(view) }
                        runCatching { view.release() }
                    },
                )
            }
        }
    }
}
