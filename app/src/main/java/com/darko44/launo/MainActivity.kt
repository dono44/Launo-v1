package com.darko44.launo

import com.darko44.launo.voice.WakeWordMatcher
import com.darko44.launo.ui.ParticleFaceView

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.net.URLEncoder
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var conversation: TextView
    private lateinit var input: EditText
    private lateinit var face: ParticleFaceView
    private lateinit var scroll: ScrollView
    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private val prefs by lazy { getSharedPreferences("launo_chat", MODE_PRIVATE) }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startListening()
            else appendMessage("LAUNO", "Le microphone n'a pas été autorisé.")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildInterface()
        conversation.text = prefs.getString(
            "history",
            "LAUNO : Bonjour ! Je suis LAUNO. Tu peux discuter, utiliser ma voix ou me demander une recherche Internet."
        ).orEmpty()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 40, 32, 24)
            setBackgroundColor(0xFF090D16.toInt())
        }
        val title = TextView(this).apply {
            text = "LAUNO"
            textSize = 32f
            setTextColor(-1)
        }
        val subtitle = TextView(this).apply {
            text = "Ton assistante • Launo / Lono"
            textSize = 15f
            setTextColor(0xFFB8C2D1.toInt())
        }
        conversation = TextView(this).apply {
            textSize = 16f
            setTextColor(-1)
            setPadding(12, 12, 12, 12)
        }
        scroll = ScrollView(this).apply {
            addView(conversation)
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 20 }
        }
        input = EditText(this).apply {
            hint = "Écris à LAUNO…"
            setTextColor(-1)
            setHintTextColor(0xFF9AA4B2.toInt())
            setSingleLine(false)
        }
        val send = Button(this).apply {
            text = "Envoyer"
            setOnClickListener {
                handleMessage(input.text.toString())
                input.setText("")
            }
        }
        val voice = Button(this).apply {
            text = "Parler"
            setOnClickListener {
                if (ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    startListening()
                } else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        val web = Button(this).apply {
            text = "Rechercher sur Internet"
            setOnClickListener {
                val query = input.text.toString().trim()
                if (query.isNotEmpty()) openWebSearch(query)
                else appendMessage("LAUNO", "Écris ce que tu veux rechercher sur Internet.")
            }
        }
        root.addView(title)
        root.addView(subtitle)
        face = ParticleFaceView(this).apply {
            contentDescription = "Visage de LAUNO animé en particules"
            layoutParams = LinearLayout.LayoutParams(-1, 190)
        }
        root.addView(face)
        root.addView(scroll)
        root.addView(input)
        root.addView(send)
        root.addView(voice)
        root.addView(web)
        setContentView(root)
    }

    private fun handleMessage(raw: String) {
        val message = raw.trim()
        if (message.isEmpty()) return
        appendMessage("Toi", message)
        val lower = message.lowercase(Locale.FRENCH)
        when {
            lower.contains("internet") || lower.startsWith("recherche ") || lower.startsWith("cherche ") -> {
                val query = message.replace(
                    Regex("(?i)^(recherche|cherche)( sur internet)?\\s*"), ""
                ).ifBlank { message }
                appendMessage("LAUNO", "Je lance une recherche Internet pour : $query")
                openWebSearch(query)
            }
            lower.contains("bonjour") || lower.contains("salut") ->
                reply("Bonjour ! Que puis-je faire pour toi ? Tu peux me demander une recherche Internet.")
            lower.contains("qui es-tu") ->
                reply("Je suis LAUNO, ton assistante Android. Mes fonctions IA avancées sont encore en cours d'intégration.")
            lower.contains("launo") || lower.contains("lono") -> reply("Je suis là !")
            else -> reply("J'ai bien reçu ton message. Mon moteur IA local n'est pas encore intégré. Tu peux déjà me demander une recherche Internet.")
        }
    }

    private fun openWebSearch(query: String) {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=$encoded")))
        } catch (_: Exception) {
            appendMessage("LAUNO", "Impossible d'ouvrir le navigateur. Vérifie ta connexion Internet.")
        }
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            appendMessage("LAUNO", "Aucun service de reconnaissance vocale n'est disponible sur ce téléphone.")
            return
        }
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
            recognizer.setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    appendMessage("LAUNO", "Je n'ai pas compris ou la reconnaissance vocale a échoué (code $error).")
                }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!text.isNullOrBlank()) {
                        if (WakeWordMatcher.containsWakeWord(text)) reply("Oui, je t'écoute. Tu as dit : $text")
                        else handleMessage(text)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer.startListening(intent)
        }
    }

    private fun reply(message: String) {
        appendMessage("LAUNO", message)
        face.setSpeaking(true)
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "launo_reply")
        window.decorView.postDelayed({ if (!isFinishing) face.setSpeaking(false) }, 3500L)
    }

    private fun appendMessage(who: String, message: String) {
        conversation.append("\n\n$who : $message")
        prefs.edit().putString("history", conversation.text.toString()).apply()
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale.FRANCE
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
