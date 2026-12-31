package com.darko44.launo

import com.darko44.launo.voice.WakeWordMatcher
import com.darko44.launo.ui.ParticleFaceView
import com.darko44.launo.ai.LaunoLlamaRuntime

import android.Manifest
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.app.DownloadManager
import android.os.Environment
import android.database.Cursor
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.app.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.net.URLEncoder
import java.util.concurrent.Executors
import org.jsoup.Jsoup
import java.util.Locale
import java.io.File
import java.security.MessageDigest
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var conversation: TextView
    private lateinit var input: EditText
    private lateinit var face: ParticleFaceView
    private lateinit var scroll: ScrollView
    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private val webExecutor = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("launo_chat", MODE_PRIVATE) }
    private var downloadReceiverRegistered = false
    private val qwenDownloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            val expectedId = prefs.getLong(KEY_QWEN_DOWNLOAD_ID, -2L)
            if (completedId == expectedId) verifyDownloadedQwenModel()
        }
    }

    companion object {
        private const val KEY_QWEN_DOWNLOAD_ID = "qwen3_download_id"
        private const val KEY_QWEN_VERIFIED_LENGTH = "qwen3_verified_length"
        private const val KEY_QWEN_VERIFIED_MODIFIED = "qwen3_verified_modified"
        private const val QWEN_FILE_NAME = "Qwen3-8B-Q4_K_M.gguf"
        private const val QWEN_URL = "https://huggingface.co/ggml-org/Qwen3-8B-GGUF/resolve/727d9924d050e83806b3471cf92c1cb11876a72a/Qwen3-8B-Q4_K_M.gguf"
        private const val QWEN_SHA256 = "a67d87633b5f5f191a5bd11e6d37cab18b9ce3d4a6af6861561e8a767352080b"
    }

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
        ContextCompat.registerReceiver(
            this, qwenDownloadReceiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        downloadReceiverRegistered = true
        startQwenDownloadIfNeeded()
    }


    /**
     * Télécharge automatiquement le modèle Qwen3 au premier lancement.
     * Le téléchargement est confié à Android DownloadManager : il continue
     * en arrière-plan et peut reprendre après une interruption. Wi-Fi uniquement
     * pour éviter de consommer plusieurs gigaoctets de données mobiles.
     */
    private fun qwenModelFile(): File? =
        getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, QWEN_FILE_NAME) }

    private fun startQwenDownloadIfNeeded() {
        val modelFile = qwenModelFile()
        if (modelFile == null) {
            appendMessage("LAUNO", "Impossible d'accéder au stockage privé pour installer Qwen3.")
            return
        }
        if (modelFile.exists() && modelFile.length() > 4_000_000_000L) {
            val cachedLength = prefs.getLong(KEY_QWEN_VERIFIED_LENGTH, -1L)
            val cachedModified = prefs.getLong(KEY_QWEN_VERIFIED_MODIFIED, -1L)
            if (cachedLength == modelFile.length() && cachedModified == modelFile.lastModified()) {
                appendMessage("LAUNO", "Qwen3-8B est déjà téléchargé. Le fichier du modèle est prêt.")
                return
            }
            verifyDownloadedQwenModel()
            return
        }

        val downloadManager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val oldId = prefs.getLong(KEY_QWEN_DOWNLOAD_ID, -1L)
        if (oldId >= 0L) {
            val query = DownloadManager.Query().setFilterById(oldId)
            downloadManager.query(query)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    if (status == DownloadManager.STATUS_PENDING ||
                        status == DownloadManager.STATUS_RUNNING ||
                        status == DownloadManager.STATUS_PAUSED) {
                        appendMessage("LAUNO", "Téléchargement de Qwen3-8B en cours ou en attente du Wi-Fi. Android le poursuit en arrière-plan.")
                        return
                    }
                }
            }
        }

        try {
            val request = DownloadManager.Request(Uri.parse(QWEN_URL))
                .setTitle("LAUNO – Qwen3-8B")
                .setDescription("Téléchargement du modèle IA local (environ 5,03 Go). Wi-Fi requis.")
                .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
                .setAllowedOverRoaming(false)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, QWEN_FILE_NAME)
            val id = downloadManager.enqueue(request)
            prefs.edit().putLong(KEY_QWEN_DOWNLOAD_ID, id).apply()
            appendMessage("LAUNO", "Je télécharge automatiquement Qwen3-8B Q4_K_M (environ 5,03 Go). Le téléchargement utilise le Wi-Fi et continue en arrière-plan. Une notification Android indique son avancement.")
        } catch (e: Exception) {
            appendMessage("LAUNO", "Impossible de démarrer le téléchargement de Qwen3 : ${e.message ?: "erreur inconnue"}.")
        }
    }

    private fun verifyDownloadedQwenModel() {
        Thread {
            val file = qwenModelFile()
            if (file == null || !file.exists()) {
                runOnUiThread { appendMessage("LAUNO", "Le téléchargement Qwen3 est terminé mais le fichier est introuvable.") }
                return@Thread
            }
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().buffered(1024 * 1024).use { stream ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (actual == QWEN_SHA256) {
                    prefs.edit()
                        .putLong(KEY_QWEN_VERIFIED_LENGTH, file.length())
                        .putLong(KEY_QWEN_VERIFIED_MODIFIED, file.lastModified())
                        .apply()
                    runOnUiThread {
                        appendMessage("LAUNO", "Qwen3-8B Q4_K_M est téléchargé et son empreinte SHA-256 est valide. Le fichier est prêt pour le moteur local.")
                    }
                } else {
                    file.delete()
                    prefs.edit().remove(KEY_QWEN_DOWNLOAD_ID)
                        .remove(KEY_QWEN_VERIFIED_LENGTH).remove(KEY_QWEN_VERIFIED_MODIFIED).apply()
                    runOnUiThread {
                        appendMessage("LAUNO", "Le contrôle d'intégrité de Qwen3 a échoué. Le fichier incomplet ou altéré a été supprimé ; le téléchargement sera relancé.")
                        startQwenDownloadIfNeeded()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { appendMessage("LAUNO", "Impossible de vérifier Qwen3 : ${e.message ?: "erreur inconnue"}.") }
            }
        }.start()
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
        val server = Button(this).apply {
            text = "Configurer le PC (GPU)"
            setOnClickListener { showPcServerSettings() }
        }
        root.addView(server)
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
        val contacts = Button(this).apply {
            text = "Choisir un contact"
            setOnClickListener {
                val pick = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                if (pick.resolveActivity(packageManager) != null) {
                    startActivityForResult(pick, 4401)
                } else appendMessage("LAUNO", "Aucune application de contacts compatible n'est disponible.")
            }
        }
        val call = Button(this).apply {
            text = "Appeler le numéro saisi"
            setOnClickListener {
                val number = input.text.toString().trim()
                if (number.isBlank()) appendMessage("LAUNO", "Saisis un numéro de téléphone.")
                else startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
            }
        }
        val sms = Button(this).apply {
            text = "Préparer un SMS"
            setOnClickListener {
                val parts = input.text.toString().trim().split(Regex("\\s+"), limit = 2)
                if (parts.size < 2) appendMessage("LAUNO", "Saisis : numéro puis message, séparés par un espace.")
                else {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", parts[0], null))
                    intent.putExtra("sms_body", parts[1])
                    startActivity(intent)
                }
            }
        }
        val calendar = Button(this).apply {
            text = "Créer un rendez-vous"
            setOnClickListener {
                val titleText = input.text.toString().trim()
                val intent = Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                intent.putExtra(android.provider.CalendarContract.Events.TITLE, titleText.ifBlank { "Rendez-vous avec LAUNO" })
                if (intent.resolveActivity(packageManager) != null) startActivity(intent)
                else appendMessage("LAUNO", "Aucune application d'agenda compatible n'est disponible.")
            }
        }
        root.addView(contacts)
        root.addView(call)
        root.addView(sms)
        root.addView(calendar)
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
            else -> {
                appendMessage("LAUNO", "Je contacte le PC GPU…")
                webExecutor.execute {
                    val pcUrl = prefs.getString("pc_api_url", "").orEmpty().trim()
                    val apiKey = prefs.getString("pc_api_key", "launo-local-change-me").orEmpty()
                    var pcFailure = "Adresse du PC non configurée"
                    if (pcUrl.isNotBlank()) {
                        try {
                            val answer = com.darko44.launo.ai.LaunoPcClient.chat(pcUrl, apiKey, message)
                            runOnUiThread { if (!isFinishing) replyFromEngine("PC GPU", answer) }
                            return@execute
                        } catch (e: Exception) { pcFailure = e.message ?: "PC inaccessible" }
                    }
                    val modelFile = qwenModelFile()
                    val verifiedLength = prefs.getLong(KEY_QWEN_VERIFIED_LENGTH, -1L)
                    val verifiedModified = prefs.getLong(KEY_QWEN_VERIFIED_MODIFIED, -1L)
                    if (modelFile == null || !modelFile.exists() || verifiedLength != modelFile.length() || verifiedModified != modelFile.lastModified()) {
                        runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "PC GPU indisponible ($pcFailure) et modèle local du téléphone non prêt.") }
                    } else {
                        runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "PC indisponible ($pcFailure). Basculement sur le téléphone…") }
                        try {
                            val answer = LaunoLlamaRuntime.generate(modelFile.absolutePath, message)
                            runOnUiThread { if (!isFinishing) replyFromEngine("Téléphone", answer) }
                        } catch (e: OutOfMemoryError) {
                            runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "Le PC est indisponible et le téléphone manque de mémoire pour Qwen3 8B.") }
                        } catch (e: Exception) {
                            runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "Les deux moteurs ont échoué. PC : $pcFailure. Téléphone : ${e.message ?: "erreur inconnue"}.") }
                        }
                    }
                }
            }        }
    }


    private fun replyFromEngine(engine: String, message: String) {
        appendMessage("LAUNO [$engine]", message)
        face.setSpeaking(true)
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "launo_reply_" + engine)
        window.decorView.postDelayed({ if (!isFinishing) face.setSpeaking(false) }, 3500L)
    }

    private fun showPcServerSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 12, 32, 0) }
        val urlInput = EditText(this).apply { hint = "http://192.168.1.25:8789"; setSingleLine(true); setText(prefs.getString("pc_api_url", "")) }
        val keyInput = EditText(this).apply { hint = "Clé API"; setSingleLine(true); setText(prefs.getString("pc_api_key", "launo-local-change-me")) }
        box.addView(TextView(this).apply { text = "Adresse du serveur PC (sans /v1/chat/completions)" })
        box.addView(urlInput)
        box.addView(TextView(this).apply { text = "Clé API" })
        box.addView(keyInput)
        AlertDialog.Builder(this).setTitle("Connexion au PC GPU").setView(box)
            .setPositiveButton("Enregistrer") { _, _ ->
                var url = urlInput.text.toString().trim().trimEnd('/')
                if (url.endsWith("/v1/chat/completions")) url = url.removeSuffix("/v1/chat/completions")
                prefs.edit().putString("pc_api_url", url).putString("pc_api_key", keyInput.text.toString().trim()).apply()
                appendMessage("LAUNO", "Serveur PC enregistré : $url. Le PC sera prioritaire, le téléphone sera le secours.")
            }
            .setNeutralButton("Tester") { _, _ ->
                val url = urlInput.text.toString().trim().trimEnd('/')
                val key = keyInput.text.toString().trim()
                webExecutor.execute {
                    try {
                        com.darko44.launo.ai.LaunoPcClient.health(url, key)
                        runOnUiThread { appendMessage("LAUNO", "Le serveur PC répond.") }
                    } catch (e: Exception) {
                        runOnUiThread { appendMessage("LAUNO", "Test PC échoué : ${e.message}") }
                    }
                }
            }.setNegativeButton("Annuler", null).show()
    }

    private fun openWebSearch(query: String) {
        appendMessage("LAUNO", "Je recherche sur le Web et je récupère les premiers résultats…")
        webExecutor.execute {
            try {
                val searchUrl = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(query, "UTF-8")
                val searchDoc = Jsoup.connect(searchUrl)
                    .userAgent("Mozilla/5.0 (Android 13; LAUNO)")
                    .timeout(15000)
                    .get()
                val links = searchDoc.select("a.result__a").take(5)
                val output = StringBuilder()
                if (links.isEmpty()) {
                    output.append("Aucun résultat exploitable n'a été retourné. Vérifie la connexion ou réessaie avec d'autres mots-clés.")
                } else {
                    output.append("Résultats Web pour : ").append(query).append("\n\n")
                    links.forEachIndexed { index, link ->
                        val url = link.absUrl("href")
                        output.append(index + 1).append(". ").append(link.text()).append("\n")
                        output.append(url).append("\n")
                        if (index == 0 && url.startsWith("http")) {
                            try {
                                val page = Jsoup.connect(url)
                                    .userAgent("Mozilla/5.0 (Android 13; LAUNO)")
                                    .timeout(12000)
                                    .get()
                                page.select("script,style,nav,footer,header,noscript").remove()
                                val text = page.body()?.text().orEmpty().take(3500)
                                if (text.isNotBlank()) output.append("\nExtrait de la première page :\n").append(text)
                            } catch (_: Exception) {
                                output.append("\nLa page principale n'a pas pu être extraite.")
                            }
                        }
                        output.append("\n\n")
                    }
                }
                runOnUiThread { appendMessage("LAUNO – Recherche Web", output.toString()) }
            } catch (e: Exception) {
                runOnUiThread {
                    appendMessage("LAUNO", "La recherche Web a échoué : ${e.message ?: "connexion indisponible"}.")
                }
            }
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


    @Deprecated("Activity result API retained for compatibility with the contact picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 4401 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(1).orEmpty()
                    val number = cursor.getString(0).orEmpty()
                    input.setText(number)
                    appendMessage("LAUNO", "Contact sélectionné : $name ($number). Tu peux préparer un appel ou un SMS.")
                }
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale.FRANCE
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        if (downloadReceiverRegistered) unregisterReceiver(qwenDownloadReceiver)
        webExecutor.shutdownNow()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
