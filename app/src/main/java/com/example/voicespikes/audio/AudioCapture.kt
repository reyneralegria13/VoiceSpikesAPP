package com.example.voicespikes.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlin.math.max

class AudioCapture(
    private val sampleRate: Int = 44100,
    private val bufferMs: Int = 20,
    private val onPcm: (ShortArray) -> Unit
) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private val bufferSize: Int
    private val record: AudioRecord

    init {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        bufferSize = max(minBuf, (sampleRate * bufferMs) / 1000)
        record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )
    }

    // --- MODIFIED FUNCTION ---
    fun start() {
        if (running) return

        // ❗️ FIX: Check if the recorder initialized properly before using it.
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            Log.e("AudioCapture", "AudioRecord could not be initialized.")
            return
        }

        running = true
        record.startRecording()
        thread = Thread {
            val buf = ShortArray(bufferSize)
            while (running) {
                val n = record.read(buf, 0, buf.size)
                if (n > 0) {
                    onPcm(buf.copyOf(n))
                }
            }
        }.apply { start() }
    }

    fun stop() {
        running = false
        try { thread?.join(400) } catch (_: InterruptedException) { }
        record.stop()
        record.release()
    }
}