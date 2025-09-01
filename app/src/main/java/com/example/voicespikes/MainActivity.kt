package com.example.voicespikes

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.voicespikes.audio.AudioEngine
import com.example.voicespikes.databinding.ActivityMainBinding
import java.util.Locale
import android.os.Handler
import android.os.Looper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

// MPAndroidChart
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.renderer.XAxisRenderer
import com.github.mikephil.charting.renderer.YAxisRenderer
import com.github.mikephil.charting.utils.MPPointF
import com.github.mikephil.charting.utils.Transformer

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var running = false

    // >>> Toggle de fonte de energia <<<
    private val USE_REAL_ENERGY = true

    // Fallback para proxy se energia real não chegar
    private val ENERGY_TIMEOUT_MS = 2_000L
    private var lastEnergySampleMs: Long = -1L
    private var fallbackProxy = false


    // Engine
    private var engine: AudioEngine? = null

    // ======= Gráfico de energia =======
    private var energyChart: LineChart? = null
    private var energyDataSet: LineDataSet? = null
    private var txtEnergyTotalView: TextView? = null
    private var t0Ms: Long = 0L
    private var lastMs: Long = 0L
    private var energyMah: Float = 0f

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    // =================== RENDERERS COM CONTORNO ===================
    // X axis: contorno preto + preenchimento branco
    private class OutlinedXAxisRenderer(
        viewPortHandler: com.github.mikephil.charting.utils.ViewPortHandler,
        xAxis: XAxis,
        trans: Transformer
    ) : XAxisRenderer(viewPortHandler, xAxis, trans) {
        override fun drawLabel(
            c: Canvas,
            formattedLabel: String,
            x: Float,
            y: Float,
            anchor: MPPointF,
            angleDegrees: Float
        ) {
            val origColor = mAxisLabelPaint.color
            val origStyle = mAxisLabelPaint.style
            val origStroke = mAxisLabelPaint.strokeWidth

            // contorno
            mAxisLabelPaint.color = Color.BLACK
            mAxisLabelPaint.style = Paint.Style.STROKE
            mAxisLabelPaint.strokeWidth = 4f
            super.drawLabel(c, formattedLabel, x, y, anchor, angleDegrees)

            // preenchimento
            mAxisLabelPaint.color = Color.WHITE
            mAxisLabelPaint.style = Paint.Style.FILL
            super.drawLabel(c, formattedLabel, x, y, anchor, angleDegrees)

            mAxisLabelPaint.color = origColor
            mAxisLabelPaint.style = origStyle
            mAxisLabelPaint.strokeWidth = origStroke
        }
    }

    // Y axis: contorno preto + preenchimento branco
    private class OutlinedYAxisRenderer(
        viewPortHandler: com.github.mikephil.charting.utils.ViewPortHandler,
        yAxis: YAxis,
        trans: Transformer
    ) : YAxisRenderer(viewPortHandler, yAxis, trans) {

        // Em 3.1.0, o método certo para sobrescrever é ESTE (não drawYLabel)
        override fun drawYLabels(
            c: Canvas,
            fixedPosition: Float,
            positions: FloatArray,
            offset: Float
        ) {
            val origColor = mAxisLabelPaint.color
            val origStyle = mAxisLabelPaint.style
            val origStroke = mAxisLabelPaint.strokeWidth

            // 1) contorno
            mAxisLabelPaint.color = Color.BLACK
            mAxisLabelPaint.style = Paint.Style.STROKE
            mAxisLabelPaint.strokeWidth = 4f
            super.drawYLabels(c, fixedPosition, positions, offset)

            // 2) preenchimento
            mAxisLabelPaint.color = Color.WHITE
            mAxisLabelPaint.style = Paint.Style.FILL
            super.drawYLabels(c, fixedPosition, positions, offset)

            mAxisLabelPaint.color = origColor
            mAxisLabelPaint.style = origStyle
            mAxisLabelPaint.strokeWidth = origStroke
        }
    }
    // ===============================================================

    // Permissão
    private val reqPerms = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            setupAudioEngine()
            toggleCapture()
        } else {
            Toast.makeText(this, R.string.permission_denied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Pega (se existir) as views do gráfico no layout. Se não existir, segue sem gráfico.
        energyChart = findViewById(R.id.lineChartEnergy)
        txtEnergyTotalView = findViewById(R.id.txtEnergyTotal)
        if (energyChart != null && txtEnergyTotalView != null) {
            initEnergyUi()
        }

        // Botão iniciar/parar
        binding.btnToggle.setOnClickListener {
            ensureMicPermission { toggleCapture() }
        }
    }

    // =============== Áudio/Modelo ===============
    private fun setupAudioEngine() {
        if (engine != null) return
        engine = AudioEngine(
            context = this,
            onPitch = { hz, conf ->
                runOnUiThread {
                    binding.txtPitch.text =
                        if (hz > 0) getString(R.string.pitch_value, hz)
                        else getString(R.string.pitch_empty)
                    binding.txtConfidence.text =
                        if (conf > 0) getString(R.string.confidence_value, conf)
                        else getString(R.string.confidence_empty)
                }
                // Se a energia REAL ainda não chegou, ativa fallback temporário com proxy
                maybeFallbackEnergyProxy(conf)
            },
            onModelRaw = { arr ->
                runOnUiThread {
                    val preview = arr.take(6).joinToString(", ") { String.format(Locale.US, "%.3f", it) }
                    val resId = if (arr.size > 6) R.string.raw_output_preview else R.string.raw_output_full
                    binding.txtRaw.text = getString(resId, preview)
                }
            },
            onModelTopResult = { label, prob ->
                runOnUiThread {
                    if (label != null && prob != null) {
                        // string posicional: "Modelo: %1$s (p=%2$.2f)"
                        binding.txtModel.text = getString(R.string.model_result, label, prob)
                    } else {
                        binding.txtModel.text = getString(R.string.model_no_labels)
                    }
                }
            },
            onEnergySample = { mA ->
                if (USE_REAL_ENERGY) {
                    lastEnergySampleMs = SystemClock.elapsedRealtime()
                    fallbackProxy = false
                    addEnergySample(mA)
                }
            },
            enableInternalEnergyEstimate = !USE_REAL_ENERGY
        )
    }

    private fun toggleCapture() {
        val audioEngine = engine ?: return
        running = !running
        if (running) {
            audioEngine.start()
            binding.btnToggle.setText(R.string.stop_capture)
            resetEnergyTimerOnly()
            lastEnergySampleMs = -1L
            fallbackProxy = false
        } else {
            audioEngine.stop()
            binding.btnToggle.setText(R.string.start_capture)
            // Se preferir limpar o gráfico ao parar, chame resetEnergyAll()
        }
    }

    private fun ensureMicPermission(next: () -> Unit) {
        val perm = Manifest.permission.RECORD_AUDIO
        when {
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED -> {
                setupAudioEngine()
                next()
            }
            shouldShowRequestPermissionRationale(perm) -> {
                Toast.makeText(this, R.string.permission_rationale, Toast.LENGTH_SHORT).show()
                reqPerms.launch(perm)
            }
            else -> reqPerms.launch(perm)
        }
    }

    // =============== Gráfico de Energia ===============
    private fun initEnergyUi() {
        // Dataset
        energyDataSet = LineDataSet(mutableListOf(), "Corrente (mA)").apply {
            lineWidth = 2f
            setDrawCircles(false)
            setDrawValues(false)
        }
        energyChart?.apply {
            data = LineData(energyDataSet)
            description.isEnabled = false
            legend.isEnabled = true
            axisLeft.axisMinimum = 0f
            axisRight.isEnabled = false
            xAxis.position = XAxis.XAxisPosition.BOTTOM
            xAxis.setDrawGridLines(false)
            setNoDataText("Sem dados ainda")

            // Cores brancas (o contorno vem do renderer)
            xAxis.textColor = Color.WHITE
            axisLeft.textColor = Color.WHITE
            axisRight.textColor = Color.WHITE

            // Renderers com contorno
            setXAxisRenderer(
                OutlinedXAxisRenderer(viewPortHandler, xAxis,
                    getTransformer(YAxis.AxisDependency.LEFT))
            )
            setRendererLeftYAxis(
                OutlinedYAxisRenderer(viewPortHandler, axisLeft,
                    getTransformer(YAxis.AxisDependency.LEFT))
            )
            setRendererRightYAxis(
                OutlinedYAxisRenderer(viewPortHandler, axisRight,
                    getTransformer(YAxis.AxisDependency.RIGHT))
            )
        }
        t0Ms = SystemClock.elapsedRealtime()
        lastMs = t0Ms
        updateEnergyLabel()
    }

    private fun maybeFallbackEnergyProxy(conf: Float) {
        if (!USE_REAL_ENERGY) return
        val now = SystemClock.elapsedRealtime()
        val since = if (lastEnergySampleMs < 0) Long.MAX_VALUE else now - lastEnergySampleMs
        if (since > ENERGY_TIMEOUT_MS) {
            fallbackProxy = true
            sampleEnergyFromConfidence(conf)
        }
    }

    // Proxy por confiança
    private fun sampleEnergyFromConfidence(conf: Float) {
        mainHandler.post {
            val now = SystemClock.elapsedRealtime()
            if (t0Ms == 0L || lastMs == 0L) {
                t0Ms = now; lastMs = now
                return@post
            }
            val dtSec = (now - lastMs) / 1000f
            if (dtSec <= 0f) return@post
            val tSec = (now - t0Ms) / 1000f
            lastMs = now

            val milliAmp = 0f + 100f * conf.coerceIn(0f, 1f)
            energyMah += milliAmp * (dtSec / 3600f)

            energyDataSet?.addEntry(Entry(tSec, milliAmp))
            energyChart?.data?.notifyDataChanged()
            energyChart?.notifyDataSetChanged()
            energyChart?.setVisibleXRangeMaximum(30f)
            energyChart?.moveViewToX(tSec)

            updateEnergyLabel()
        }
    }

    // Energia real
    private fun addEnergySample(mA: Float) {
        mainHandler.post {
            val now = SystemClock.elapsedRealtime()
            if (t0Ms == 0L || lastMs == 0L) {
                t0Ms = now; lastMs = now
                return@post
            }
            val dtSec = (now - lastMs) / 1000f
            if (dtSec <= 0f) return@post
            val tSec = (now - t0Ms) / 1000f
            lastMs = now

            energyMah += mA * (dtSec / 3600f)

            energyDataSet?.addEntry(Entry(tSec, mA))
            energyChart?.data?.notifyDataChanged()
            energyChart?.notifyDataSetChanged()
            energyChart?.setVisibleXRangeMaximum(30f)
            energyChart?.moveViewToX(tSec)

            updateEnergyLabel()
        }
    }

    private fun updateEnergyLabel() {
        txtEnergyTotalView?.text = getString(R.string.energy_total, energyMah)
    }

    private fun resetEnergyAll() {
        energyDataSet?.clear()
        energyChart?.data = LineData(energyDataSet)
        energyChart?.invalidate()
        energyMah = 0f
        t0Ms = SystemClock.elapsedRealtime()
        lastMs = t0Ms
        updateEnergyLabel()
    }

    private fun resetEnergyTimerOnly() {
        t0Ms = SystemClock.elapsedRealtime()
        lastMs = t0Ms
    }
}
