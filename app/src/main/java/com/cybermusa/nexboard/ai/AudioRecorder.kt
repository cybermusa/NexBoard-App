package com.cybermusa.nexboard.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Records the microphone as 16 kHz mono PCM.
 * - Every 100 ms frame goes to [onFrame] while recording, so it can be streamed live.
 * - At the same time it is compressed to an AAC (ADTS) file that Gemini accepts as "audio/aac".
 *   That file is the fallback when streaming fails, and it survives a closed keyboard.
 */
class AudioRecorder(private val context: Context) {

    val file: File get() = File(context.cacheDir, "nexboard_recording.aac")

    /**
     * A finished recording that has not been turned into text yet. It stays until the text is
     * inserted, so a network error or a closed keyboard never loses what the user said.
     */
    val pending: File get() = File(context.cacheDir, "nexboard_pending.aac")

    /** Set when the microphone or the encoder reported an error while recording. */
    @Volatile
    var failed = false
        private set
    val mimeType = "audio/aac"

    /** Called on the recording thread with each 100 ms frame of 16-bit little-endian PCM. */
    @Volatile
    var onFrame: ((ByteArray) -> Unit)? = null

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null
    @Volatile
    private var lastPeak = 0

    val isRecording: Boolean get() = running

    /**
     * Throws if the microphone cannot be opened. [forSpeech]: the speech-tuned mic source
     * (no automatic gain), best for dictation; false for Listen (a voice from the speaker).
     */
    @SuppressLint("MissingPermission")
    fun start(forSpeech: Boolean = true) {
        file.delete()
        failed = false
        lastPeak = 0
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) throw IllegalStateException("No microphone")
        val source = if (forSpeech) MediaRecorder.AudioSource.VOICE_RECOGNITION else MediaRecorder.AudioSource.MIC
        val r = AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, FRAME_BYTES * 4))
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            throw IllegalStateException("Microphone not ready")
        }
        val encoder = try {
            AacFileWriter(file)
        } catch (e: Exception) {
            r.release()
            throw e
        }
        try {
            r.startRecording()
        } catch (e: Exception) {
            r.release()
            encoder.close()
            throw e
        }
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            r.release()
            encoder.close()
            throw IllegalStateException("Microphone busy")
        }
        record = r
        running = true
        thread = Thread({ loop(r, encoder) }, "nexboard-mic").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    private fun loop(r: AudioRecord, encoder: AacFileWriter) {
        val frame = ByteArray(FRAME_BYTES)
        val started = System.currentTimeMillis()
        try {
            while (running) {
                var got = 0
                while (got < FRAME_BYTES && running) {
                    val n = r.read(frame, got, FRAME_BYTES - got)
                    if (n < 0) {
                        failed = true
                        Log.w(TAG, "mic read error $n")
                        running = false
                        break
                    }
                    got += n
                }
                if (got <= 0) continue
                val pcm = if (got == FRAME_BYTES) frame.copyOf() else frame.copyOf(got)
                lastPeak = peak(pcm)
                try {
                    encoder.write(pcm)
                } catch (e: Exception) {
                    failed = true
                    Log.w(TAG, "encoder error: ${e.message}")
                }
                onFrame?.invoke(pcm)
                if (System.currentTimeMillis() - started >= MAX_DURATION_MS) running = false
            }
        } finally {
            try {
                encoder.close()
            } catch (e: Exception) {
                Log.w(TAG, "encoder close: ${e.message}")
            }
        }
    }

    /** 0..100, for the level bar. */
    fun level(): Int = (lastPeak * 100 / 20_000).coerceIn(0, 100)

    /** Returns true if a usable recording was saved. */
    fun stop(): Boolean {
        val r = record ?: return file.length() > MIN_BYTES
        record = null
        running = false
        onFrame = null
        thread?.join(1_500)
        thread = null
        try {
            r.stop()
        } catch (e: Exception) {
            Log.w(TAG, "stop failed: ${e.message}")
        } finally {
            r.release()
        }
        val bytes = file.length()
        Log.i(TAG, "recording stopped: bytes=$bytes failed=$failed")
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

    /** Compresses PCM to AAC-LC while recording and writes ADTS frames (each one stands alone). */
    private class AacFileWriter(target: File) {
        private val out = FileOutputStream(target)
        private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        private val info = MediaCodec.BufferInfo()
        private var samples = 0L

        init {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME_BYTES * 2)
            }
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
            } catch (e: Exception) {
                codec.release()
                out.close()
                throw e
            }
        }

        fun write(pcm: ByteArray) {
            var pos = 0
            while (pos < pcm.size) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index < 0) {
                    drain(false)
                    continue
                }
                val buf = codec.getInputBuffer(index) ?: continue
                buf.clear()
                val n = minOf(buf.remaining(), pcm.size - pos)
                buf.put(pcm, pos, n)
                codec.queueInputBuffer(index, 0, n, samples * 1_000_000L / RATE, 0)
                samples += n / 2
                pos += n
                drain(false)
            }
        }

        fun close() {
            try {
                var index = -1
                for (i in 0 until 50) {
                    index = codec.dequeueInputBuffer(10_000)
                    if (index >= 0) break
                    drain(false)
                }
                if (index >= 0) {
                    codec.queueInputBuffer(index, 0, 0, samples * 1_000_000L / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    drain(true)
                }
                codec.stop()
            } finally {
                codec.release()
                out.close()
            }
        }

        private fun drain(untilEnd: Boolean) {
            var idle = 0
            while (true) {
                val index = codec.dequeueOutputBuffer(info, if (untilEnd) 10_000 else 0)
                when {
                    index >= 0 -> {
                        val buf = codec.getOutputBuffer(index)
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (buf != null && info.size > 0 && !config) {
                            val data = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.get(data)
                            out.write(adtsHeader(data.size + 7))
                            out.write(data)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!untilEnd || ++idle > 100) return
                    }
                    else -> Unit // format or buffers changed: keep going
                }
            }
        }

        /** 7-byte ADTS header: AAC-LC, 16 kHz (index 8), mono. */
        private fun adtsHeader(length: Int): ByteArray {
            val profile = 2 // AAC LC
            val freqIndex = 8 // 16000 Hz
            val channels = 1
            return byteArrayOf(
                0xFF.toByte(),
                0xF1.toByte(),
                (((profile - 1) shl 6) + (freqIndex shl 2) + (channels shr 2)).toByte(),
                (((channels and 3) shl 6) + (length shr 11)).toByte(),
                ((length and 0x7FF) shr 3).toByte(),
                (((length and 7) shl 5) + 0x1F).toByte(),
                0xFC.toByte(),
            )
        }
    }

    companion object {
        const val RATE = 16_000
        /** 100 ms of 16-bit mono audio. */
        const val FRAME_BYTES = RATE / 10 * 2
        const val MAX_DURATION_MS = 5 * 60 * 1000
        private const val BITRATE = 32_000
        private const val MIN_BYTES = 1_000L
        private const val PENDING_KEEP_MS = 30 * 60 * 1000L
        private const val TAG = "NexBoardAi"

        private fun peak(pcm: ByteArray): Int {
            var max = 0
            var i = 0
            while (i + 1 < pcm.size) {
                val s = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
                val a = abs(s.toShort().toInt())
                if (a > max) max = a
                i += 2
            }
            return max
        }
    }
}
