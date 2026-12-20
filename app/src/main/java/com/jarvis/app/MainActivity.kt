package com.jarvis.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }

        fun label(t: String) = TextView(this).apply { text = t; textSize = 16f; setPadding(0, pad, 0, 0) }
        fun button(t: String, onClick: () -> Unit) = Button(this).apply { text = t; setOnClickListener { onClick() } }

        col.addView(TextView(this).apply { text = "JARVIS"; textSize = 28f })

        col.addView(label("1. Chave da API Gemini (grátis, aistudio.google.com)"))
        val key = EditText(this).apply {
            hint = "AIza..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(Prefs.apiKey(this@MainActivity))
        }
        col.addView(key)
        col.addView(button("Salvar chave") { Prefs.setApiKey(this, key.text.toString()); status.text = "Chave salva." })

        col.addView(label("2. Permissões"))
        col.addView(button("Permitir microfone, notificações e ligações") {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.CALL_PHONE), 1
            )
        })
        col.addView(button("Ativar acessibilidade do Jarvis") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        col.addView(label("3. Ligar"))
        col.addView(button("Iniciar escuta (diga \"Jarvis, ...\")") {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != 0) {
                status.text = "Permita o microfone primeiro."
            } else {
                ContextCompat.startForegroundService(this, Intent(this, VoiceService::class.java))
                status.text = "Jarvis ouvindo."
            }
        })
        col.addView(button("Parar escuta") {
            stopService(Intent(this, VoiceService::class.java)); status.text = "Jarvis parado."
        })

        col.addView(label("Testar por texto"))
        val cmd = EditText(this).apply { hint = "ex.: abra o Chrome e pesquise o tempo em São Paulo" }
        col.addView(cmd)
        col.addView(button("Enviar comando") {
            val c = cmd.text.toString()
            if (c.isNotBlank()) {
                status.text = "Executando..."
                CoroutineScope(Dispatchers.Main).launch { status.text = Agent.run(applicationContext, c) }
            }
        })

        status = TextView(this).apply { textSize = 16f; setPadding(0, pad, 0, 0) }
        col.addView(status)
        setContentView(ScrollView(this).apply { addView(col) })
    }
}
