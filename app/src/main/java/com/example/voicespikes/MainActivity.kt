package com.example.voicespikes

import android.Manifest
import android.content.pm.PackageManager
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

    // 1. Mude 'engine' para ser anulável (nullable) e inicie como null.
    private var engine: AudioEngine? = null

    private val reqPerms = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            // Garante que o engine seja criado antes de tentar usá-lo.
            setupAudioEngine()
            toggleCapture()
        } else {
            Toast.makeText(this, "Permissão de microfone negada", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // ❗️ REMOVA a inicialização do 'engine' daqui.

        binding.btnToggle.setOnClickListener {
            // A lógica de permissão agora lida com a inicialização.
            ensureMicPermission { toggleCapture() }
        }
    }

    // 2. Crie uma função para configurar o engine somente quando necessário.
    private fun setupAudioEngine() {
        if (engine != null) return // Já foi inicializado, não faz nada.

        engine = AudioEngine(
            context = this,
            onPitch = { hz, conf ->
                runOnUiThread {
                    binding.txtPitch.text = if (hz > 0) getString(R.string.pitch_value, hz) else getString(R.string.pitch_empty)
                    binding.txtConfidence.text = if (conf > 0) getString(R.string.confidence_value, conf) else getString(R.string.confidence_empty)
                }
            },
            onModelRaw = { arr ->
                runOnUiThread {
                    val preview = arr.take(6).joinToString(", ") { String.format(Locale.US, "%.3f", it) }
                    val resourceId = if (arr.size > 6) R.string.raw_output_preview else R.string.raw_output_full
                    binding.txtRaw.text = getString(resourceId, preview)
                }
            },
            onModelTopResult = { label, prob ->
                runOnUiThread {
                    if (label != null && prob != null) {
                        binding.txtModel.text = getString(R.string.model_result, label, prob)
                    } else {
                        binding.txtModel.text = getString(R.string.model_no_labels)
                    }
                }
            }
        )
    }

    private fun toggleCapture() {
        // 3. Verifique se o engine existe antes de usá-lo.
        val audioEngine = engine ?: return // Se for nulo, não faz nada.

        running = !running
        if (running) {
            audioEngine.start()
            // MUDANÇA: Usa o recurso de string
            binding.btnToggle.setText(R.string.stop_capture)
        } else {
            audioEngine.stop()
            // MUDANÇA: Usa o recurso de string
            binding.btnToggle.setText(R.string.start_capture)
        }
    }

    private fun ensureMicPermission(next: () -> Unit) {
        val perm = Manifest.permission.RECORD_AUDIO
        when {
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED -> {
                // 4. Se a permissão já existe, garanta que o engine está configurado.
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
}