package com.example.voicespikes.audio

import kotlin.math.abs
import kotlin.math.min

data class PitchResult(val frequencyHz: Float, val probability: Float)

class YinPitchDetector(
    private val sampleRate: Int,
    private val bufferSize: Int = 2048,
    private val threshold: Float = 0.1f
) {
    private val diff = FloatArray(bufferSize / 2)
    private val cmnd = FloatArray(bufferSize / 2)

    fun getPitch(buffer: ShortArray): PitchResult {
        val n = min(bufferSize, buffer.size)
        // difference function
        for (tau in 0 until diff.size) {
            var sum = 0.0
            var i = 0
            while (i + tau < n) {
                val d = buffer[i].toInt() - buffer[i + tau].toInt()
                sum += (d * d).toDouble()
                i++
            }
            diff[tau] = sum.toFloat()
        }

        // cumulative mean normalized difference function
        cmnd[0] = 1f
        var running = 0.0
        for (tau in 1 until diff.size) {
            running += diff[tau].toDouble()
            cmnd[tau] = (diff[tau] * tau / running).toFloat()
        }

        // absolute threshold
        var tau = 2
        while (tau < cmnd.size - 1 && cmnd[tau] > threshold) tau++

        if (tau >= cmnd.size - 1) {
            return PitchResult(0f, 0f)
        }

        // parabolic interpolation around tau
        val x0 = cmnd[tau - 1]
        val x1 = cmnd[tau]
        val x2 = cmnd[tau + 1]
        val denom = (x2 + x0 - 2f * x1)
        val betterTau = if (abs(denom) < 1e-6f) tau.toFloat() else tau + 0.5f * (x0 - x2) / denom

        val freq = sampleRate / betterTau
        val prob = 1f - x1
        return PitchResult(freq, prob.coerceIn(0f, 1f))
    }
}