package com.example.voicespikes.ml

import android.content.Context
import com.example.voicespikes.util.Assets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.pytorch.IValue
import org.pytorch.Module
import org.pytorch.Tensor
import kotlin.math.min

interface OnModelOutputListener {
    fun onModelRawOutput(output: FloatArray)
    fun onModelTop1(label: String?, probability: Float?)
}

/**
 * Carrega um modelo TorchScript dos assets (padrão "app_model.pt") e consome janelas de 1s,
 * reamostrando para modelSampleRate (padrão 16k). Se existir 'labels.txt' (uma por linha),
 * aplica softmax e emite o top-1.
 */
class ModelRunner(
    private val context: Context,
    private val listener: OnModelOutputListener,
    private val modelAssetName: String = "app_model.pt",
    private val labelsAssetName: String = "labels.txt",
    private val inputSeconds: Float = 1.0f,
    private val sourceSampleRate: Int = 44100,
    private val modelSampleRate: Int = 16000
) {
    private val module: Module by lazy {
        Module.load(Assets.assetFilePath(context, modelAssetName))
    }

    private val labels: List<String>? by lazy {
        try {
            context.assets.open(labelsAssetName).bufferedReader().readLines().ifEmpty { null }
        } catch (_: Exception) { null }
    }

    private val outLen = (modelSampleRate * inputSeconds).toInt()
    private val accum = FloatArray((sourceSampleRate * inputSeconds).toInt())
    @Volatile private var accumPos = 0

    private val scope = CoroutineScope(Dispatchers.Default)

    fun offerPcm(input: ShortArray) {
        // Converte para float em [-1, 1]
        val f = FloatArray(input.size)
        for (i in input.indices) f[i] = input[i] / 32768.0f

        // Acumula 1s no SR de origem
        synchronized(this) {
            val need = accum.size - accumPos
            val take = min(need, f.size)
            System.arraycopy(f, 0, accum, accumPos, take)
            accumPos += take

            if (accumPos >= accum.size) {
                val slice = accum.copyOf(accum.size)
                accumPos = 0
                scope.launch {
                    val out = runOnce(slice)
                    listener.onModelRawOutput(out)
                    val labs = labels
                    if (labs != null) {
                        val probs = softmax(out)
                        val (idx, p) = argmax(probs)
                        val label = labs.getOrNull(idx)
                        listener.onModelTop1(label, p)
                    } else {
                        listener.onModelTop1(null, null)
                    }
                }
            }
        }
    }

    private fun runOnce(source1s: FloatArray): FloatArray {
        val resampled = resampleLinear(source1s, sourceSampleRate, modelSampleRate, outLen)
        val tensor = Tensor.fromBlob(resampled, longArrayOf(1, resampled.size.toLong()))
        val outTensor = module.forward(IValue.from(tensor)).toTensor()
        val data = outTensor.dataAsFloatArray
        return data.copyOf(data.size)
    }

    private fun resampleLinear(x: FloatArray, fsIn: Int, fsOut: Int, outLen: Int): FloatArray {
        if (fsIn == fsOut && x.size == outLen) return x
        val ratio = fsIn.toDouble() / fsOut.toDouble()
        val y = FloatArray(outLen)
        for (i in 0 until outLen) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, x.lastIndex)
            val idx1 = (idx0 + 1).coerceAtMost(x.lastIndex)
            val frac = (pos - idx0)
            val v = (1.0 - frac) * x[idx0] + frac * x[idx1]
            y[i] = v.toFloat()
        }
        return y
    }

    private fun softmax(x: FloatArray): FloatArray {
        val maxv = x.maxOrNull() ?: 0f
        val exps = FloatArray(x.size)
        var sum = 0.0
        for (i in x.indices) {
            val e = kotlin.math.exp((x[i] - maxv).toDouble()).toFloat()
            exps[i] = e
            sum += e
        }
        val s = sum.toFloat().coerceAtLeast(1e-9f)
        for (i in x.indices) exps[i] /= s
        return exps
    }

    private fun argmax(x: FloatArray): Pair<Int, Float> {
        var bi = 0
        var bv = Float.NEGATIVE_INFINITY
        for (i in x.indices) {
            if (x[i] > bv) { bv = x[i]; bi = i }
        }
        return bi to bv
    }
}
