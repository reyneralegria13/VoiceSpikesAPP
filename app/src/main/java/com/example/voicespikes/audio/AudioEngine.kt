package com.example.voicespikes.audio

import android.content.Context
import com.example.voicespikes.ml.ModelRunner
import com.example.voicespikes.ml.OnModelOutputListener

class AudioEngine(
    private val context: Context,
    private val onPitch: (hz: Float, conf: Float) -> Unit,
    private val onModelRaw: (FloatArray) -> Unit,
    private val onModelTop1: (String?, Float?) -> Unit
) : OnModelOutputListener {

    private val sampleRate = 44100
    private val capture = AudioCapture(sampleRate, 20) { onPcm(it) }
    private val fft = FftAnalyzer(2048)
    private val yin = YinPitchDetector(sampleRate, 2048, 0.1f)

    private val model = ModelRunner(
        context = context,
        listener = this,
        modelAssetName = "app_model.pt",
        labelsAssetName = "labels.txt",
        inputSeconds = 1.0f,
        sourceSampleRate = sampleRate,
        modelSampleRate = 16000
    )

    fun start() = capture.start()
    fun stop() = capture.stop()

    private fun onPcm(chunk: ShortArray) {
        // Pitch (just for display)
        val res = yin.getPitch(chunk)
        onPitch(res.frequencyHz, res.probability)

        // Feed model
        model.offerPcm(chunk)
    }

    override fun onModelRawOutput(output: FloatArray) {
        onModelRaw(output)
    }

    override fun onModelTop1(label: String?, probability: Float?) {
        onModelTop1(label, probability)
    }
}