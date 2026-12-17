package com.barta.keyboard.ai

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File

/** Records the microphone to an AAC file that Gemini accepts as "audio/aac" (from VoiceQuill). */
class AudioRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null

    val file: File get() = File(context.cacheDir, "barta_recording.aac")

    /**
     * A finished recording that has not been turned into text yet. It stays until the text is
     * inserted, so a network error or a closed keyboard never loses what the user said.
     */
    val pending: File get() = File(context.cacheDir, "barta_pending.aac")

    /** Set when the recorder reported an error while recording. */
    var failed = false
        private set
    val mimeType = "audio/aac"

    val isRecording: Boolean get() = recorder != null

    /** Throws if the microphone cannot be opened. */
    fun start() {
        file.delete()
        failed = false
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(32_000)
            r.setMaxDuration(MAX_DURATION_MS)
            r.setOutputFile(file.absolutePath)
            r.setOnErrorListener { _, what, extra ->
                failed = true
                Log.w(TAG, "recorder error $what/$extra")
            }
            r.prepare()
            r.start()
        } catch (e: Exception) {
            r.release()
            throw e
        }
        recorder = r
    }

    /** 0..100, for the level bar. */
    fun level(): Int = try {
        ((recorder?.maxAmplitude ?: 0) * 100 / 20_000).coerceIn(0, 100)
    } catch (e: Exception) {
        0
    }

    /** Returns true if a usable recording was saved. */
    fun stop(): Boolean {
        val r = recorder ?: return false
        recorder = null
        val ok = try {
            r.stop()
            true
        } catch (e: RuntimeException) {
            // stop() can throw even after a long recording on some phones. AAC (ADTS) frames
            // stand alone, so whatever reached the file is still usable: check the size.
            Log.w(TAG, "stop failed: ${e.message}")
            false
        } finally {
            r.release()
        }
        val bytes = file.length()
        Log.i(TAG, "recording stopped: stopOk=$ok bytes=$bytes failed=$failed")
        return bytes > MIN_BYTES
    }

    /** Moves the finished recording to [pending] and returns it. */
    fun keep(): File {
        pending.delete()
        if (!file.renameTo(pending)) {
            file.copyTo(pending, overwrite = true)
            file.delete()
        }
        return pending
    }

    /** The pending recording, if one is waiting and not too old to matter. */
    fun waiting(): File? = pending.takeIf {
        it.exists() && it.length() > MIN_BYTES && System.currentTimeMillis() - it.lastModified() < PENDING_KEEP_MS
    }

    fun cancel() {
        stop()
        file.delete()
    }

    companion object {
        const val MAX_DURATION_MS = 5 * 60 * 1000
        private const val MIN_BYTES = 1_000L
        private const val PENDING_KEEP_MS = 30 * 60 * 1000L
        private const val TAG = "BartaAi"
    }
}
