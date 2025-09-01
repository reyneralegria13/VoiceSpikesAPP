package com.example.voicespikes.audio

import org.jtransforms.fft.DoubleFFT_1D
import kotlin.math.*

class FftAnalyzer(private val fftSize: Int = 2048) {

    // Janela de Hann
    private val window = DoubleArray(fftSize) { i ->
        0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))
    }

    private val fft = DoubleFFT_1D(fftSize.toLong())
    private val buf = DoubleArray(fftSize)

    /**
     * Retorna espectro single-sided em amplitude linear (0..1),
     * já normalizado (divide por N e dobra bins 1..Nyquist-1).
     */
    fun magnitude(input: ShortArray): DoubleArray {
        val n = min(fftSize, input.size)

        // Copia, normaliza para [-1,1] e aplica janela
        for (i in 0 until n) {
            buf[i] = (input[i] / 32768.0) * window[i]
        }
        // Zera o restante se o frame for menor que fftSize
        for (i in n until fftSize) buf[i] = 0.0

        // FFT real in-place (layout empacotado do JTransforms)
        fft.realForward(buf)

        val outBins = fftSize / 2 + 1
        val mags = DoubleArray(outBins)

        // Escala: JTransforms não normaliza; dividimos por N
        // Bins 1..Nyquist-1 são dobrados para espectro single-sided
        val scale = 1.0 / fftSize

        // DC
        mags[0] = abs(buf[0]) * scale

        // Nyquist
        mags[outBins - 1] = abs(buf[1]) * scale

        // Demais pares (Re, Im)
        var j = 2
        for (k in 1 until outBins - 1) {
            val re = buf[j]
            val im = buf[j + 1]
            // 2x para single-sided
            mags[k] = 2.0 * hypot(re, im) * scale
            j += 2
        }

        return mags
    }

    /**
     * Converte o espectro para dBFS (0 dB ≈ full-scale).
     * floorDb define o piso de ruído para evitar -Inf.
     */
    fun magnitudeDb(input: ShortArray, floorDb: Double = -120.0): DoubleArray {
        val lin = magnitude(input)
        val eps = 1e-12
        val db = DoubleArray(lin.size)
        for (i in lin.indices) {
            val v = max(lin[i], eps)
            db[i] = 20.0 * log10(v)
            if (db[i] < floorDb) db[i] = floorDb
        }
        return db
    }
}
