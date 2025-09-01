package com.example.voicespikes.audio

import android.content.Context
import com.example.voicespikes.ml.ModelRunner
import com.example.voicespikes.ml.OnModelOutputListener
import java.util.Collections
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class AudioEngine(
    private val context: Context,
    private val onPitch: (hz: Float, conf: Float) -> Unit,
    private val onModelRaw: (FloatArray) -> Unit,
    private val onModelTopResult: (String?, Float?) -> Unit,
    // Callback opcional: quem quiser plugar gráfico/telemetria de energia usa aqui
    private val onEnergySample: (Float) -> Unit = {},
    // Se true, emite amostras de energia estimadas por RMS; se false, NÃO emite (use reportRealEnergy)
    private val enableInternalEnergyEstimate: Boolean = true
) : OnModelOutputListener {

    // ===== Parâmetros de áudio/feature =====
    private val sampleRate = 44100
    private val frameSize = 2048
    private val hopSize = 1024
    private val modelWindow = 550 // janela de features para o modelo

    // ===== Pipeline =====
    private val capture = AudioCapture(sampleRate, 20) { onPcm(it) }
    private val fft = FftAnalyzer(frameSize)
    private val yin = YinPitchDetector(sampleRate, frameSize, 0.1f)

    private val model = ModelRunner(
        context = context,
        listener = this
    )

    // ===== Buffers sincronizados =====
    private val audioBuffer = Collections.synchronizedList(mutableListOf<Short>())
    private val featureBuffer = Collections.synchronizedList(mutableListOf<Float>())

    // ===== Controle =====
    fun start() = capture.start()

    fun stop() {
        capture.stop()
        synchronized(audioBuffer) { audioBuffer.clear() }
        synchronized(featureBuffer) { featureBuffer.clear() }
    }

    /**
     * Se você tiver medição REAL de corrente (mA), chame isto.
     * Não faz nada além de repassar pelo callback.
     */
    fun reportRealEnergy(mA: Float) {
        onEnergySample(mA)
    }

    // ===== Callback de PCM da captura =====
    private fun onPcm(chunk: ShortArray) {
        // 1) Acumula áudio
        synchronized(audioBuffer) { audioBuffer.addAll(chunk.toList()) }

        // 2) Extrai frames de 2048 com hop 1024 e computa 11 features por frame
        while (true) {
            val frame: ShortArray? = synchronized(audioBuffer) {
                if (audioBuffer.size < frameSize) null
                else ShortArray(frameSize) { i -> audioBuffer[i] }
            }
            if (frame == null) break

            val features = extractElevenFeatures(frame)
            synchronized(featureBuffer) { featureBuffer.addAll(features.toList()) }

            synchronized(audioBuffer) {
                val removeN = min(hopSize, audioBuffer.size)
                if (removeN > 0) audioBuffer.subList(0, removeN).clear()
            }
        }

        // 3) Quando tiver janela cheia de features, envia ao modelo
        while (true) {
            val input: FloatArray? = synchronized(featureBuffer) {
                if (featureBuffer.size < modelWindow) null
                else FloatArray(modelWindow) { i -> featureBuffer[i] }
            }
            if (input == null) break

            model.offerFeatures(input)

            synchronized(featureBuffer) {
                val removeN = min(modelWindow, featureBuffer.size)
                if (removeN > 0) featureBuffer.subList(0, removeN).clear()
            }
        }

        // 4) Pitch (YIN)
        val res = yin.getPitch(chunk)
        onPitch(res.frequencyHz, res.probability)

        // 5) Emite energia ESTIMADA por RMS (apenas se habilitado)
        if (enableInternalEnergyEstimate) {
            onEnergySample(estimateMilliAmps(chunk))
        }
    }

    // Estima corrente: base 50 mA + 150 mA * RMS(normalizado)
    private fun estimateMilliAmps(chunk: ShortArray): Float {
        if (chunk.isEmpty()) return 1f
        var sum = 0.0
        for (s in chunk) {
            val x = s.toDouble() / 32768.0 // [-1, 1]
            sum += x * x
        }
        val rms = sqrt(sum / chunk.size).toFloat()
        val base = 1f
        val scale = 150f
        return base + scale * rms
    }

    // 11 features por média de bandas do espectro
    private fun extractElevenFeatures(audioFrame: ShortArray): FloatArray {
        val mags = fft.magnitude(audioFrame) // DoubleArray ou FloatArray, conforme sua implementação
        val numFftBins = mags.size
        val numFeatures = 11
        val binsPerFeature = max(1, numFftBins / numFeatures)

        val features = FloatArray(numFeatures)
        var fIdx = 0
        while (fIdx < numFeatures) {
            val start = fIdx * binsPerFeature
            var end = start + binsPerFeature
            if (end > numFftBins) end = numFftBins

            var sumMag = 0.0
            var count = 0
            var j = start
            while (j < end) {
                sumMag += mags[j].toDouble() // funciona para Double ou Float
                count++
                j++
            }
            features[fIdx] = if (count > 0) (sumMag / count).toFloat() else 0f
            fIdx++
        }
        return features
    }

    // ===== Saídas do modelo =====
    override fun onModelRawOutput(output: FloatArray) {
        onModelRaw(output)
    }

    override fun onModelTop1(label: String?, probability: Float?) {
        onModelTopResult(label, probability)
    }
}
