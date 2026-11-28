package io.github.bickworld555.hiddenchat

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

/**
 * Item 6 native voice-note capture: records the mic to a temp file with Android's [MediaRecorder], the native
 * counterpart of the WebView's MediaRecorder (src/components/VoiceRecorderBar.jsx). The output matches what the web
 * records and both players accept — OGG/Opus on API 29+ (the web records webm/opus; OGG/Opus is the closest Android
 * can produce and plays in the web `<audio>` and the native ExoPlayer VoicePlayback alike), falling back to MPEG-4/AAC
 * (.m4a) on older devices. The caller encrypts + uploads + sends the file as a `voice:` note ([NativeVoiceSend]).
 *
 * One recording at a time; [start] cleans up any prior one. The mic is opened only on an explicit [start]; [cancel]
 * discards the file (slide-to-cancel), [stop] finalises it for sending.
 */
class NativeVoiceRecorder {
    data class Clip(val file: File, val mime: String, val seconds: Int)

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var ogg = false
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null

    /** Elapsed whole seconds since [start] (0 when idle) — for the on-screen recording timer. */
    fun elapsedSeconds(): Int = if (startedAt == 0L) 0 else ((SystemClock.elapsedRealtime() - startedAt) / 1000L).toInt()

    /** Open the mic and begin recording. Returns false (no state changed) when the recorder could not start. */
    fun start(context: Context): Boolean {
        release(discard = true)
        val useOgg = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val target = File(context.cacheDir, "voice_${System.currentTimeMillis()}.${if (useOgg) "ogg" else "m4a"}")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            if (useOgg) {
                r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
                r.setAudioSamplingRate(48_000)
                r.setAudioEncodingBitRate(24_000)
            } else {
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setAudioSamplingRate(44_100)
                r.setAudioEncodingBitRate(64_000)
            }
            r.setAudioChannels(1)
            r.setOutputFile(target.absolutePath)
            r.prepare()
            r.start()
        } catch (failed: Throwable) {
            android.util.Log.w("NativeVoiceRecorder", "start failed", failed)
            try { r.release() } catch (ignored: Throwable) { /* nothing to free */ }
            target.delete()
            return false
        }
        recorder = r
        file = target
        ogg = useOgg
        startedAt = SystemClock.elapsedRealtime()
        return true
    }

    /** Finish recording and hand back the finalised clip (null when nothing usable was captured). */
    fun stop(): Clip? {
        val r = recorder
        val f = file
        val seconds = elapsedSeconds().coerceAtLeast(1)
        recorder = null
        startedAt = 0L
        if (r == null || f == null) return null
        try {
            r.stop()
        } catch (failed: Throwable) {
            // A stop so soon after start that nothing was written throws; treat it as a cancel.
            try { r.release() } catch (ignored: Throwable) {}
            f.delete()
            file = null
            return null
        }
        try { r.release() } catch (ignored: Throwable) {}
        file = null
        if (!f.exists() || f.length() == 0L) { f.delete(); return null }
        return Clip(f, if (ogg) "audio/ogg" else "audio/mp4", seconds)
    }

    /** Discard the in-progress recording (slide-to-cancel), deleting the temp file. */
    fun cancel() = release(discard = true)

    private fun release(discard: Boolean) {
        recorder?.let {
            try { it.stop() } catch (ignored: Throwable) {}
            try { it.release() } catch (ignored: Throwable) {}
        }
        recorder = null
        if (discard) file?.delete()
        file = null
        startedAt = 0L
    }
}
