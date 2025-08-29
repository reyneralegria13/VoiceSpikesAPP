package com.example.voicespikes.audio

import android.content.Context
import com.example.voicespikes.ml.ModelRunner
import com.example.voicespikes.ml.OnModelOutputListener
import java.util.Collections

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
        listener = this
        // Não precisamos mais passar os parâmetros de sample rate aqui,
        // pois o ModelRunner agora só se preocupa com as características.
    )

    // --- NOVAS PROPRIEDADES PARA BUFFER ---

    // 1. Buffer para acumular o áudio bruto que chega do microfone.
    private val audioBuffer = Collections.synchronizedList(mutableListOf<Short>())

    // 2. Buffer para acumular os vetores de características.
    private val featureBuffer = Collections.synchronizedList(mutableListOf<Float>())

    // 3. Tamanho da janela de áudio para processar 1 frame de características.
    // E o "pulo" (hop) para a próxima janela (50% de sobreposição é comum).
    private val frameSize = 2048
    private val hopSize = 1024

    fun start() = capture.start()
    fun stop() {
        capture.stop()
        // Limpa os buffers ao parar
        audioBuffer.clear()
        featureBuffer.clear()
    }

    private fun onPcm(chunk: ShortArray) {
        // Adiciona o novo chunk de áudio ao nosso buffer principal
        audioBuffer.addAll(chunk.toList())

        // Processa o buffer de áudio enquanto houver dados suficientes para uma janela completa
        while (audioBuffer.size >= frameSize) {
            val audioFrame = synchronized(audioBuffer) {
                // Pega uma janela de áudio do buffer
                ShortArray(frameSize) { audioBuffer[it] }
            }

            val features = extractElevenFeatures(audioFrame)

            featureBuffer.addAll(features.toList())

            synchronized(audioBuffer) {
                repeat(hopSize) { if (audioBuffer.isNotEmpty()) audioBuffer.removeAt(0) }
            }
        }

        // Dispara a inferência do modelo quando acumulamos 50 quadros de características
        while (featureBuffer.size >= 550) { // 50 quadros * 11 características
            val modelInput = synchronized(featureBuffer) {
                // Pega as 550 características do buffer
                FloatArray(550) { featureBuffer[it] }
            }

            // Envia as características para o modelo!
            model.offerFeatures(modelInput)

            // Limpa o buffer de características para começar a acumular o próximo lote
            synchronized(featureBuffer) {
                repeat(550) { if (featureBuffer.isNotEmpty()) featureBuffer.removeAt(0) }
            }
        }

        // A análise de pitch pode continuar como antes, se desejar, usando a última janela de áudio
        val res = yin.getPitch(chunk) // Ou use 'audioFrame' se preferir
        onPitch(res.frequencyHz, res.probability)
    }

    private fun extractElevenFeatures(audioFrame: ShortArray): FloatArray {
        val fftMagnitude = fft.magnitude(audioFrame)
        val numFftBins = fftMagnitude.size // Deverá ser 1025

        val numFeatures = 11

        val binsPerFeature = numFftBins / numFeatures // Aprox. 1025 / 11 = 93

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
        onModelTop1(label, probability)
    }
}