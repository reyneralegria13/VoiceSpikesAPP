package com.example.voicespikes

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.voicespikes.audio.AudioEngine
import com.example.voicespikes.databinding.ActivityMainBinding
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var running = false
    private lateinit var engine: AudioEngine

    private val reqPerms = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) toggleCapture()
        else Toast.makeText(this, "Permissão de microfone negada", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        engine = AudioEngine(
            context = this,
            onPitch = { hz, conf ->
                runOnUiThread {
                    val p = if (hz > 0) String.format(Locale.US, "%.1f Hz", hz) else "--"
                    val c = if (conf > 0) String.format(Locale.US, "%.2f", conf) else "--"
                    binding.txtPitch.text = "Pitch: " + p
                    binding.txtConfidence.text = "Confiança: " + c
                }
            },
            onModelRaw = { arr ->
                runOnUiThread {
                    val preview = arr.take(6).joinToString(", ") { String.format(Locale.US, "%.3f", it) }
                    binding.txtRaw.text = "Saída bruta: [" + preview + if (arr.size > 6) ", ...]" else "]"
                }
            },
            onModelTop1 = { label, prob ->
                runOnUiThread {
                    if (label != null && prob != null) {
                        binding.txtModel.text = "Modelo: $label (p=%.2f)".format(Locale.US, prob)
                    } else {
                        binding.txtModel.text = "Modelo: saída disponível (sem labels.txt)"
                    }
                }
            }
        )

        binding.btnToggle.setOnClickListener {
            ensureMicPermission { toggleCapture() }
        }
    }

    private fun toggleCapture() {
        running = !running
        if (running) {
            engine.start()
            binding.btnToggle.text = "Parar captura"
        } else {
            engine.stop()
            binding.btnToggle.text = "Iniciar captura"
        }
    }

    private fun ensureMicPermission(next: () -> Unit) {
        val perm = Manifest.permission.RECORD_AUDIO
        when {
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED -> next()
            shouldShowRequestPermissionRationale(perm) -> {
                Toast.makeText(this, "Precisamos do microfone para processar o áudio", Toast.LENGTH_SHORT).show()
                reqPerms.launch(perm)
            }
            else -> reqPerms.launch(perm)
        }
    }
}