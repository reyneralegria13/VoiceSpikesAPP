package com.example.voicespikes.audio

import android.content.Context
import com.example.voicespikes.ml.ModelRunner
import com.example.voicespikes.ml.OnModelOutputListener
import java.util.Collections

class AudioEngine(
    private val context: Context,
    private val onPitch: (hz: Float, conf: Float) -> Unit,
    private val onModelRaw: (FloatArray) -> Unit,
    private val onModelTopResult: (String?, Float?) -> Unit
) : OnModelOutputListener {

    private val sampleRate = 44100
    private val capture = AudioCapture(sampleRate, 20) { onPcm(it) }
    private val fft = FftAnalyzer(2048)
    private val yin = YinPitchDetector(sampleRate, 2048, 0.1f)

    private val model = ModelRunner(
        context = context,
        listener = this
    )

    private val audioBuffer = Collections.synchronizedList(mutableListOf<Short>())
    private val featureBuffer = Collections.synchronizedList(mutableListOf<Float>())
    private val frameSize = 2048
    private val hopSize = 1024

    fun start() = capture.start()
    fun stop() {
        capture.stop()
        audioBuffer.clear()
        featureBuffer.clear()
    }

    private fun onPcm(chunk: ShortArray) {
        audioBuffer.addAll(chunk.toList())

        while (audioBuffer.size >= frameSize) {
            val audioFrame = synchronized(audioBuffer) {
                ShortArray(frameSize) { audioBuffer[it] }
            }
            val features = extractElevenFeatures(audioFrame)
            featureBuffer.addAll(features.toList())
            synchronized(audioBuffer) {
                repeat(hopSize) { if (audioBuffer.isNotEmpty()) audioBuffer.removeAt(0) }
            }
        }

        while (featureBuffer.size >= 550) {
            val modelInput = synchronized(featureBuffer) {
                FloatArray(550) { featureBuffer[it] }
            }
            model.offerFeatures(modelInput)
            synchronized(featureBuffer) {
                repeat(550) { if (featureBuffer.isNotEmpty()) featureBuffer.removeAt(0) }
            }
        }

        val res = yin.getPitch(chunk)
        onPitch(res.frequencyHz, res.probability)
    }

    private fun extractElevenFeatures(audioFrame: ShortArray): FloatArray {
        val fftMagnitude = fft.magnitude(audioFrame)
        val numFftBins = fftMagnitude.size
        val numFeatures = 11
        val binsPerFeature = numFftBins / numFeatures
        val features = FloatArray(numFeatures)
        for (i in 0 until numFeatures) {
            val startBin = i * binsPerFeature
            val endBin = startBin + binsPerFeature
            var sumOfMagnitudes = 0.0f
            for (j in startBin until endBin) {
                if (j < numFftBins) {
                    sumOfMagnitudes += fftMagnitude[j].toFloat()
                }
            }
            val averageMagnitude = sumOfMagnitudes / binsPerFeature
            features[i] = averageMagnitude
        }
        return features
    }

    override fun onModelRawOutput(output: FloatArray) {
        onModelRaw(output)
    }

    override fun onModelTop1(label: String?, probability: Float?) {
        // AVISO CORRIGIDO: Adicione a chamada que faltava aqui
        onModelTopResult(label, probability)
    }
}