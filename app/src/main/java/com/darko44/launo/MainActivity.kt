package com.darko44.launo

import com.darko44.launo.voice.WakeWordMatcher
import com.darko44.launo.voice.LaunoNeuralVoice
import com.darko44.launo.voice.FilteredAudioInput
import com.darko44.launo.ui.ParticleFaceView
import com.darko44.launo.ai.LaunoLlamaRuntime

import android.Manifest
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.app.DownloadManager
import android.os.Environment
import android.os.Build
import android.database.Cursor
import android.database.ContentObserver
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.MediaStore
import android.telephony.SmsManager
import android.provider.CalendarContract
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ContentValues
import android.provider.Settings
import android.app.NotificationManager
import android.app.NotificationChannel
import android.app.Notification
import android.app.role.RoleManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.media.MediaPlayer
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionService
import android.content.ComponentName
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface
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
    private lateinit var micButton: Button
    private lateinit var face: ParticleFaceView
    private lateinit var scroll: ScrollView
    private lateinit var downloadLabel: TextView
    private lateinit var downloadProgress: ProgressBar
    private lateinit var launoWebView: WebView
    private val uiHandler = Handler(Looper.getMainLooper())
    private var lastDownloadedBytes = 0L
    private var lastProgressTime = 0L
    private var currentDownloadSpeed = 0L
    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var filteredAudioInput: FilteredAudioInput? = null
    private var ttsReady = false
    private var listeningActive = false
    private var listeningStarting = false
    private var userStoppedListening = false
    private var restartingListening = false
    private var launoSpeaking = false
    private var restartGeneration = 0
    private var consecutiveSpeechErrors = 0
    private var acceptNextSpeech = false
    private var speechStartToken = 0
    private val webExecutor = Executors.newSingleThreadExecutor()
    private val aiExecutor = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("launo_chat", MODE_PRIVATE) }
    private var downloadReceiverRegistered = false
    private var musicPlayer: MediaPlayer? = null
    private var musicTracks: MutableList<Pair<Uri, String>> = mutableListOf()
    private var musicIndex: Int = -1
    private var smsObserver: ContentObserver? = null
    private var lastObservedSmsKey: String = ""
    private var pendingContactAction: String? = null
    private var pendingContactName: String = ""
    private var pendingContactBody: String = ""
    private var pendingSmsContact: LaunoContact? = null
    private var pendingSmsBody: String = ""
    private var awaitingSmsBody = false
    private var awaitingSmsConfirmation = false
    private var pendingCallContact: LaunoContact? = null
    private var pendingContactChoices: List<LaunoContact> = emptyList()
    private var pendingChoiceAction: String = ""
    private var pendingChoiceBody: String = ""
    private val qwenDownloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            val voiceId = prefs.getLong(KEY_LAUNO_VOICE_DOWNLOAD_ID, -2L)
            if (completedId == voiceId) {
                installLaunoVoiceModel()
                return
            }
            val expectedId = prefs.getLong(KEY_QWEN_DOWNLOAD_ID, -2L)
            if (completedId == expectedId) verifyDownloadedQwenModel()
        }
    }

    companion object {
        private const val KEY_QWEN_DOWNLOAD_ID = "qwen3_17b_download_id"
        private const val KEY_LAUNO_VOICE_DOWNLOAD_ID = "launo_neural_voice_download_id"
        private const val LAUNO_VOICE_ARCHIVE = "launo-fr-siwis-medium.tar.bz2"
        private const val LAUNO_VOICE_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-fr_FR-siwis-medium.tar.bz2"
        private const val KEY_QWEN_VERIFIED_LENGTH = "qwen3_17b_verified_length"
        private const val KEY_QWEN_VERIFIED_MODIFIED = "qwen3_17b_verified_modified"
        private const val QWEN_FILE_NAME = "Qwen3-1.7B-Q4_K_M.gguf"
        private const val QWEN_URL = "https://huggingface.co/ggml-org/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf"
        private const val QWEN_SHA256 = "d2387ca2dbfee2ffabce7120d3770dadca0b293052bc2f0e138fdc940d9bc7b5"
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startListening()
            else appendMessage("LAUNO", "Le microphone n'a pas été autorisé.")
        }

    private val contactsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = pendingContactAction
            val name = pendingContactName
            val body = pendingContactBody
            pendingContactAction = null
            pendingContactName = ""
            pendingContactBody = ""
            if (granted && action != null) resolveContactAndContinue(name, action, body)
            else appendMessage("LAUNO", "L'accès aux contacts a été refusé. Autorise-le dans les paramètres Android pour utiliser les noms de tes contacts.")
        }


    private var pendingSmsReadAloud = false
    private val readSmsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                if (pendingSmsReadAloud) readLatestSmsAloud() else showSmsConversations()
            } else appendMessage("LAUNO", "L'accès aux SMS a été refusé.")
            pendingSmsReadAloud = false
        }

    private fun requestSmsRead(aloud: Boolean) {
        pendingSmsReadAloud = aloud
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) {
            if (aloud) readLatestSmsAloud() else showSmsConversations()
            pendingSmsReadAloud = false
        } else readSmsPermissionLauncher.launch(Manifest.permission.READ_SMS)
    }

    private val musicPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) openMusicLibrary() else appendMessage("LAUNO", "L'accès aux fichiers audio a été refusé.")
        }

    private val calendarPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.READ_CALENDAR] == true) {
                showAgenda()
            } else {
                appendMessage("LAUNO", "L'accès à l'agenda a été refusé. Tu peux l'autoriser dans les paramètres Android.")
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            appendMessage("LAUNO", if (granted) "Les notifications sont autorisées." else "Les notifications sont désactivées. Tu pourras les activer dans les paramètres Android.")
            requestMicrophoneAtStartup()
        }

    private fun requestMicrophoneAtStartup() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (ttsReady) {
            startListening()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildInterface()
        conversation.text = prefs.getString(
            "history",
            "LAUNO : Bonjour ! Je suis LAUNO. Tu peux discuter hors ligne avec mon IA locale, utiliser ma voix ou rechercher sur Internet."
        ).orEmpty()
        ContextCompat.registerReceiver(
            this, qwenDownloadReceiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )
        downloadReceiverRegistered = true
        createLaunoNotificationChannel()
        startLaunoVoiceDownloadIfNeeded()
        startQwenDownloadIfNeeded()
        startDownloadProgressUpdates()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestMicrophoneAtStartup()
        }
        uiHandler.postDelayed({ requestAssistantRoleIfNeeded() }, 2500L)
    }

    private fun requestAssistantRoleIfNeeded() {
        if (prefs.getBoolean("assistant_role_prompted", false)) return
        prefs.edit().putBoolean("assistant_role_prompted", true).apply()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                try {
                    startActivityForResult(roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), 4402)
                    appendMessage("LAUNO", "Choisis LAUNO comme assistante par défaut dans la fenêtre Android pour remplacer Gemini.")
                } catch (e: Exception) {
                    appendMessage("LAUNO", "Ouvre les paramètres Android pour choisir LAUNO comme application d'assistance.")
                }
            } else if (roleManager?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true) {
                appendMessage("LAUNO", "Je suis déjà ton assistante Android par défaut.")
            } else {
                appendMessage("LAUNO", "Ce téléphone ne propose pas le rôle d'assistante Android standard.")
            }
        } else {
            try {
                startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            } catch (_: Exception) {
                appendMessage("LAUNO", "Choisis LAUNO dans les paramètres d'assistance Android si cette option est disponible.")
            }
        }
    }


    /**
     * Télécharge automatiquement le modèle Qwen3 au premier lancement.
     * Le téléchargement est confié à Android DownloadManager : il continue
     * en arrière-plan et peut reprendre après une interruption. Wi-Fi uniquement
     * pour éviter de consommer plusieurs gigaoctets de données mobiles.
     */

    private fun startLaunoVoiceDownloadIfNeeded() {
        // Le chargement du modèle ONNX peut prendre plusieurs secondes : ne jamais bloquer l'écran.
        Thread {
            val installed = LaunoNeuralVoice.loadInstalled(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (installed) {
                    appendMessage("LAUNO", "Ma voix neuronale française est chargée et prête.")
                } else {
                    val reason = LaunoNeuralVoice.lastError()
                    if (reason.isNotBlank()) appendMessage("LAUNO", "Diagnostic voix locale : $reason")
                    enqueueLaunoVoiceDownload()
                }
            }
        }.start()
    }

    private fun enqueueLaunoVoiceDownload() {
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val oldId = prefs.getLong(KEY_LAUNO_VOICE_DOWNLOAD_ID, -1L)
        if (oldId >= 0L) {
            manager.query(DownloadManager.Query().setFilterById(oldId))?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    if (status == DownloadManager.STATUS_PENDING || status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PAUSED) {
                        appendMessage("LAUNO", "Je télécharge ma voix française personnelle (environ 67 Mo). Elle fonctionnera ensuite sans Internet.")
                        return
                    }
                }
            }
        }
        try {
            val request = DownloadManager.Request(Uri.parse(LAUNO_VOICE_URL))
                .setTitle("LAUNO – Voix française")
                .setDescription("Installation de la voix neuronale féminine française hors ligne")
                .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, LAUNO_VOICE_ARCHIVE)
            val id = manager.enqueue(request)
            prefs.edit().putLong(KEY_LAUNO_VOICE_DOWNLOAD_ID, id).apply()
            appendMessage("LAUNO", "Je télécharge ma voix neuronale française (environ 67 Mo). Après installation, je parlerai avec ma voix locale sans dépendre de Google.")
        } catch (e: Exception) {
            appendMessage("LAUNO", "Impossible de télécharger ma voix personnelle : " + (e.message ?: "erreur inconnue"))
        }
    }

    private fun installLaunoVoiceModel() {
        Thread {
            val archive = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), LAUNO_VOICE_ARCHIVE)
            try {
                val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                val id = prefs.getLong(KEY_LAUNO_VOICE_DOWNLOAD_ID, -1L)
                var status = -1
                var reason = 0
                var reportedBytes = -1L
                if (id >= 0L) {
                    manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                            reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                            reportedBytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        }
                    }
                }
                check(status == DownloadManager.STATUS_SUCCESSFUL) {
                    "Téléchargement vocal non terminé (état $status, code $reason, ${reportedBytes.coerceAtLeast(0L)} octets)"
                }
                check(archive.isFile) { "Archive vocale introuvable dans le stockage privé de LAUNO" }
                check(archive.length() == 67_207_459L) {
                    "Archive vocale tronquée : ${archive.length()} octets reçus sur 67 207 459"
                }
                val ready = LaunoNeuralVoice.installFromArchive(this, archive)
                runOnUiThread {
                    if (ready) {
                        prefs.edit().remove(KEY_LAUNO_VOICE_DOWNLOAD_ID).apply()
                        appendMessage("LAUNO", "Ma voix neuronale française est installée et prête. Elle fonctionne maintenant hors ligne.")
                    } else appendMessage("LAUNO", "Le moteur vocal n'a pas chargé le modèle : " + LaunoNeuralVoice.lastError() + ". La voix de secours reste active.")
                }
            } catch (e: Exception) {
                val detail = e.message ?: "erreur inconnue"
                runOnUiThread {
                    appendMessage("LAUNO", "Installation de ma voix impossible : $detail. Je conserve la voix de secours et je pourrai retenter le téléchargement.")
                }
                if (archive.exists() && archive.length() != 67_207_459L) archive.delete()
                prefs.edit().remove(KEY_LAUNO_VOICE_DOWNLOAD_ID).apply()
            }
        }.start()
    }

    private fun qwenModelFile(): File? =
        getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, QWEN_FILE_NAME) }

    private fun startQwenDownloadIfNeeded() {
        val modelFile = qwenModelFile()
        if (modelFile == null) {
            appendMessage("LAUNO", "Impossible d'accéder au stockage privé pour installer Qwen3.")
            return
        }
        if (modelFile.exists() && modelFile.length() > 1_150_000_000L) {
            val cachedLength = prefs.getLong(KEY_QWEN_VERIFIED_LENGTH, -1L)
            val cachedModified = prefs.getLong(KEY_QWEN_VERIFIED_MODIFIED, -1L)
            if (cachedLength == modelFile.length() && cachedModified == modelFile.lastModified()) {
                appendMessage("LAUNO", "Qwen3-1.7B est déjà téléchargé. Le fichier du modèle est prêt.")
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
                        appendMessage("LAUNO", "Téléchargement de Qwen3-1.7B en cours ou en attente du Wi-Fi. Android le poursuit en arrière-plan.")
                        return
                    }
                }
            }
        }

        try {
            val request = DownloadManager.Request(Uri.parse(QWEN_URL))
                .setTitle("LAUNO – Qwen3-1.7B")
                .setDescription("Téléchargement du modèle IA local (environ 1,28 Go). Wi-Fi ou données mobiles (4G/5G) autorisés.")
                .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, QWEN_FILE_NAME)
            val id = downloadManager.enqueue(request)
            prefs.edit().putLong(KEY_QWEN_DOWNLOAD_ID, id).apply()
            appendMessage("LAUNO", "Je télécharge automatiquement Qwen3-1.7B Q4_K_M (environ 1,28 Go). Le téléchargement utilise le Wi-Fi ou les données mobiles (4G/5G), même sur réseau mobile, et continue en arrière-plan. Une notification Android indique son avancement.")
        } catch (e: Exception) {
            appendMessage("LAUNO", "Impossible de démarrer le téléchargement de Qwen3 : ${e.message ?: "erreur inconnue"}.")
        }
    }

    /**
     * Affiche dans l'application la progression réelle fournie par Android DownloadManager.
     * Le suivi continue pendant que l'écran LAUNO est visible.
     */
    private fun startDownloadProgressUpdates() {
        val update = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                refreshDownloadProgress()
                val label = org.json.JSONObject.quote(downloadLabel.text.toString())
                if (::launoWebView.isInitialized) launoWebView.evaluateJavascript("window.LaunoUI&&LaunoUI.model($label)", null)
                uiHandler.postDelayed(this, 1000L)
            }
        }
        uiHandler.post(update)
    }

    private fun refreshDownloadProgress() {
        val modelFile = qwenModelFile()
        val id = prefs.getLong(KEY_QWEN_DOWNLOAD_ID, -1L)
        if (modelFile != null && modelFile.exists() &&
            prefs.getLong(KEY_QWEN_VERIFIED_LENGTH, -1L) == modelFile.length() &&
            prefs.getLong(KEY_QWEN_VERIFIED_MODIFIED, -1L) == modelFile.lastModified()) {
            downloadProgress.progress = 100
            downloadLabel.text = "Modèle Qwen3 prêt • empreinte SHA-256 calculée"
            return
        }
        if (id < 0L) {
            downloadProgress.progress = 0
            downloadLabel.text = "Modèle Qwen3 : préparation du téléchargement…"
            return
        }
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (!cursor.moveToFirst()) {
                downloadLabel.text = "Téléchargement Qwen3 : en attente de démarrage"
                return
            }
            val downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceAtLeast(0L)
            val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val now = System.currentTimeMillis()
            if (lastProgressTime > 0L && now > lastProgressTime && downloaded >= lastDownloadedBytes) {
                currentDownloadSpeed = ((downloaded - lastDownloadedBytes) * 1000L) / (now - lastProgressTime)
            }
            lastDownloadedBytes = downloaded
            lastProgressTime = now
            if (total > 0L) downloadProgress.progress = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
            val amount = String.format(Locale.FRANCE, "%.2f", downloaded / 1_000_000_000.0)
            val totalText = if (total > 0L) String.format(Locale.FRANCE, "%.2f", total / 1_000_000_000.0) else "?"
            val speed = if (currentDownloadSpeed > 0L) String.format(Locale.FRANCE, "%.1f Mo/s", currentDownloadSpeed / 1_000_000.0) else "calcul…"
            val eta = if (total > downloaded && currentDownloadSpeed > 0L) {
                val seconds = (total - downloaded) / currentDownloadSpeed
                val minutes = seconds / 60L
                if (minutes >= 60L) "${minutes / 60} h ${minutes % 60} min" else "${minutes} min"
            } else "—"
            val percent = if (total > 0L) "${downloadProgress.progress} %" else "calcul du total…"
            when (status) {
                DownloadManager.STATUS_PENDING -> downloadLabel.text = "Qwen3 : en attente du réseau • $amount / $totalText Go"
                DownloadManager.STATUS_RUNNING -> downloadLabel.text = "Téléchargement Qwen3 • $percent\n$amount / $totalText Go • $speed • reste $eta"
                DownloadManager.STATUS_PAUSED -> downloadLabel.text = "Qwen3 en pause • réseau indisponible • $amount / $totalText Go"
                DownloadManager.STATUS_SUCCESSFUL -> {
                    downloadProgress.progress = 100
                    downloadLabel.text = "Téléchargement terminé • calcul SHA-256 en arrière-plan (peut prendre quelques minutes)…"
                }
                DownloadManager.STATUS_FAILED -> {
                    val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    downloadLabel.text = "Échec du téléchargement Qwen3 (code $reason). Relance LAUNO ou vérifie le Wi-Fi."
                }
                else -> downloadLabel.text = "État du téléchargement Qwen3 : $amount / $totalText Go"
            }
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
                if (file.length() > 1_150_000_000L && (QWEN_SHA256.isBlank() || actual == QWEN_SHA256)) {
                    prefs.edit()
                        .putLong(KEY_QWEN_VERIFIED_LENGTH, file.length())
                        .putLong(KEY_QWEN_VERIFIED_MODIFIED, file.lastModified())
                        .putString("qwen25_local_sha256", actual)
                        .apply()
                    runOnUiThread {
                        appendMessage("LAUNO", "Qwen3-1.7B Q4_K_M est téléchargé. Son empreinte SHA-256 a été calculée et enregistrée ; le modèle est prêt.")
                    }
                } else {
                    file.delete()
                    prefs.edit().remove(KEY_QWEN_DOWNLOAD_ID)
                        .remove(KEY_QWEN_VERIFIED_LENGTH).remove(KEY_QWEN_VERIFIED_MODIFIED).apply()
                    runOnUiThread {
                        appendMessage("LAUNO", "Le fichier téléchargé est incomplet ou invalide. Le fichier incomplet ou altéré a été supprimé ; le téléchargement sera relancé.")
                        startQwenDownloadIfNeeded()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { appendMessage("LAUNO", "Impossible de vérifier Qwen3 : ${e.message ?: "erreur inconnue"}.") }
            }
        }.start()
    }

    private fun buildInterface() {
        window.statusBarColor = android.graphics.Color.rgb(2, 8, 23)
        window.navigationBarColor = android.graphics.Color.rgb(2, 8, 23)
        window.decorView.systemUiVisibility = 0

        val root = android.widget.FrameLayout(this)
        launoWebView = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.rgb(2, 8, 23))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) = showChat()
            }
            addJavascriptInterface(LaunoWebBridge(), "LaunoNative")
        }
        root.addView(launoWebView, android.widget.FrameLayout.LayoutParams(-1, -1))

        // Vues techniques cachées : les fonctions de conversation et de téléchargement existantes les utilisent.
        val hidden = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = android.view.View.GONE
        }
        conversation = TextView(this)
        scroll = ScrollView(this).apply { addView(conversation) }
        input = EditText(this)
        micButton = Button(this).apply { text = "🎙" }
        face = ParticleFaceView(this)
        downloadLabel = TextView(this)
        downloadProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        hidden.addView(scroll, LinearLayout.LayoutParams(1, 1))
        hidden.addView(input, LinearLayout.LayoutParams(1, 1))
        hidden.addView(micButton, LinearLayout.LayoutParams(1, 1))
        hidden.addView(face, LinearLayout.LayoutParams(1, 1))
        hidden.addView(downloadLabel, LinearLayout.LayoutParams(1, 1))
        hidden.addView(downloadProgress, LinearLayout.LayoutParams(1, 1))
        root.addView(hidden, android.widget.FrameLayout.LayoutParams(1, 1))
        setContentView(root)
        launoWebView.loadUrl("file:///android_asset/index.html")
    }

    private inner class LaunoWebBridge {
        @JavascriptInterface
        fun action(name: String) {
            runOnUiThread {
                when (name) {
                    "mic" -> {
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else if (listeningActive || listeningStarting) {
                            userStoppedListening = true
                            listeningActive = false
                            listeningStarting = false
                            restartingListening = false
                            acceptNextSpeech = false
                            speechStartToken++
                            try { speechRecognizer?.cancel() } catch (_: Exception) {}
                            updateWebVoiceState(false, "Écoute arrêtée.")
                        } else {
                            userStoppedListening = false
                            restartingListening = false
                            acceptNextSpeech = true
                            startListening()
                        }
                    }
                    "call" -> showCallDialog()
                    "sms" -> showSmsComposer()
                    "contacts" -> {
                        try {
                            startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), 4401)
                        } catch (_: Exception) {
                            appendMessage("LAUNO", "Ouverture des contacts impossible.")
                        }
                    }
                    "clear" -> confirmClearConversation()
                    "music" -> requestMusicLibrary()
                    "notification" -> sendLaunoNotification("LAUNO", "Notification de test : les alertes LAUNO sont actives.")
                    "settings" -> showLaunoVoiceSettings()
                    "about" -> AlertDialog.Builder(this@MainActivity)
                        .setTitle("LAUNO v1.11.2")
                        .setMessage("Ton assistante personnelle. IA locale, commandes vocales, appels, SMS et recherches Internet.")
                        .setPositiveButton("Fermer", null).show()
                }
            }
        }
    }

    private fun updateWebVoiceState(listening: Boolean, message: String = "") {
        if (!::launoWebView.isInitialized || isFinishing || isDestroyed) return
        val safe = org.json.JSONObject.quote(message)
        launoWebView.post {
            launoWebView.evaluateJavascript(
                "if(window.LaunoUI){window.LaunoUI.listening($listening);window.LaunoUI.status($safe);}",
                null
            )
        }
    }

    private fun handleMessage(raw: String) {
        val message = raw.trim()
        if (message.isEmpty()) return
        appendMessage("Toi", message)
        val lower = message.lowercase(Locale.FRENCH)
        when {
            lower.startsWith("souviens-toi que ") || lower.startsWith("souviens toi que ") ||
                lower.startsWith("mémorise que ") || lower.startsWith("memorise que ") -> {
                val note = message.substringAfter("que", "").trim()
                if (note.isBlank()) reply("Dis-moi précisément ce que tu veux que je mémorise.")
                else {
                    val notes = loadPersonalMemories().toMutableList()
                    if (notes.none { it.equals(note, ignoreCase = true) }) notes.add(note)
                    savePersonalMemories(notes)
                    reply("C'est enregistré dans ma mémoire personnelle sur ce téléphone : $note")
                }
                return
            }
            lower in listOf("qu'est-ce que tu sais de moi", "que sais-tu de moi", "rappelle-toi de moi", "montre ma mémoire", "ma mémoire") -> {
                val notes = loadPersonalMemories()
                reply(if (notes.isEmpty()) "Ma mémoire personnelle est encore vide. Tu peux me dire « Souviens-toi que… » pour enregistrer une information." else "Voici ce que j'ai mémorisé sur ce téléphone :\n" + notes.mapIndexed { i, note -> "${i + 1}. $note" }.joinToString("\n"))
                return
            }
            lower.startsWith("oublie ") || lower.startsWith("oublie que ") -> {
                val target = message.substringAfter(" ", "").removePrefix("que ").trim()
                val notes = loadPersonalMemories().filterNot { it.equals(target, ignoreCase = true) }
                savePersonalMemories(notes)
                reply("J'ai retiré cette information de ma mémoire personnelle si elle y était enregistrée.")
                return
            }
            pendingContactChoices.isNotEmpty() -> {
                val choice = Regex("""^\s*(\d+)\s*$""").matchEntire(lower)?.groupValues?.get(1)?.toIntOrNull()
                if (lower in listOf("annule", "annuler", "non", "stop")) {
                    pendingContactChoices = emptyList()
                    reply("Choix du contact annulé.")
                } else if (choice == null || choice !in 1..pendingContactChoices.size) {
                    reply("Dis le numéro du contact, par exemple 1 ou 2, ou annule.")
                } else {
                    val contact = pendingContactChoices[choice - 1]
                    val action = pendingChoiceAction
                    val body = pendingChoiceBody
                    pendingContactChoices = emptyList()
                    pendingChoiceAction = ""
                    pendingChoiceBody = ""
                    continueContactAction(contact, action, body)
                }
                return
            }
            awaitingSmsBody -> {
                if (lower in listOf("annule", "annuler", "non", "stop")) {
                    clearPendingSms()
                    reply("D'accord, le SMS est annulé.")
                } else {
                    pendingSmsBody = message
                    awaitingSmsBody = false
                    awaitingSmsConfirmation = true
                    val prompt = "Je vais envoyer à " + (pendingSmsContact?.name ?: "ce contact") + " : " + pendingSmsBody + ". Dis oui pour envoyer ou non pour annuler."
                    appendMessage("LAUNO", prompt)
                    speakAsLauno(prompt, "launo_sms_confirm")
                }
                return
            }
            awaitingSmsConfirmation -> {
                if (lower in listOf("oui", "oui envoie", "envoie", "confirme", "vas-y", "vas y")) sendPendingSms()
                else if (lower in listOf("non", "annule", "annuler", "stop")) {
                    clearPendingSms()
                    reply("D'accord, je n'envoie pas le SMS.")
                } else reply("Dis oui pour envoyer le SMS ou non pour annuler.")
                return
            }
            lower in listOf("supprime la conversation", "efface la conversation", "supprimer la conversation", "effacer la conversation", "vide la conversation", "efface tout", "supprime tout") -> {
                confirmClearConversation()
                return
            }
            lower.startsWith("envoie une notification ") || lower.startsWith("notification ") -> {
                val content = message.substringAfter(" ").substringAfter(" ", "").trim().ifBlank { "Notification envoyée par LAUNO." }
                sendLaunoNotification("LAUNO", content)
                reply("Je viens de créer une notification sur ton téléphone.")
                return
            }
            lower.startsWith("appelle ") || lower.startsWith("apelle ") || lower.startsWith("appeler ") || lower.startsWith("téléphone ") || lower.startsWith("telephone ") -> {
                val contactName = message.replace(Regex("(?i)^(appelle|apelle|appeler|téléphone|telephone)\\s*"), "").trim()
                if (contactName.matches(Regex("[+0-9() .-]{5,}"))) showCallDialog(contactName)
                else requestContactAction(contactName, "call")
                return
            }
            lower.startsWith("sms ") || lower.startsWith("envoie un sms") || lower.startsWith("envoie un message") || lower.startsWith("envoi un sms") -> {
                val cleaned = message.replace(
                    Regex("(?i)^(?:sms|envoie un sms|envoi un sms|envoie un message)\\s*(?:à|a)?\\s*"), ""
                ).trim()
                val split = cleaned.split(Regex("\\s*(?::|;|\\bpour\\b)\\s*"), limit = 2)
                val contactName = split.firstOrNull().orEmpty().trim()
                val body = split.getOrNull(1).orEmpty().trim()
                if (contactName.isBlank()) {
                    reply("À qui veux-tu envoyer le SMS ?")
                } else if (contactName.matches(Regex("[+0-9() .-]{5,}"))) {
                    showSmsComposer(contactName, body)
                } else {
                    requestContactAction(contactName, "sms", body)
                }
                return
            }

            lower.contains("lis mes sms") || lower.contains("lis mes messages") || lower.contains("dernier sms") -> {
                requestSmsRead(true)
                return
            }
            lower.contains("conversations sms") || lower.contains("mes conversations") || lower == "mes sms" || lower == "mes messages" -> {
                requestSmsRead(false)
                return
            }

            lower.contains("agenda") || lower.contains("mes rendez-vous") || lower.contains("mes rendez vous") || lower.contains("mes rdv") -> {
                requestCalendarAccess()
                return
            }
            lower.contains("rendez-vous") || lower.contains("rendez vous") || lower.contains("ajoute") && lower.contains("calendrier") -> {
                openCalendarEventEditor(message)
                return
            }
            lower in listOf("pause", "pause la musique", "mets en pause", "arrête la musique", "stop musique") -> {
                if (musicPlayer?.isPlaying == true) { musicPlayer?.pause(); reply("Musique en pause.") } else reply("Aucune musique n'est en cours de lecture.")
                return
            }
            lower in listOf("reprends", "reprends la musique", "reprend la musique", "relance la musique", "lecture") -> {
                if (musicPlayer != null) { musicPlayer?.start(); reply("Je reprends la musique.") } else requestMusicLibrary()
                return
            }
            lower in listOf("suivant", "morceau suivant", "musique suivante", "piste suivante") -> { playNextTrack(); return }
            lower in listOf("précédent", "precedent", "morceau précédent", "musique précédente", "piste précédente") -> { playPreviousTrack(); return }
            lower.startsWith("ouvre ") -> { launchInstalledApp(message.substringAfter("ouvre ").trim()); return }
            lower.contains("musique") || lower.contains("mets un morceau") || lower.contains("lance la musique") || lower.contains("joue de la musique") -> {
                requestMusicLibrary()
                return
            }
            lower.contains("internet") || lower.startsWith("recherche ") || lower.startsWith("cherche ") || lower.startsWith("fais une recherche") -> {
                val query = message.replace(
                    Regex("(?i)^(fais\\s+)?(une\\s+)?(recherche|cherche)(\\s+sur)?(\\s+internet)?\\s*"), ""
                ).ifBlank { message }
                appendMessage("LAUNO", "Je lance une recherche Internet pour : $query")
                openWebSearch(query)
            }
            Regex("""^(bonjour|salut|coucou)[ !.?]*$""").matches(lower) ->
                reply("Bonjour ! Que puis-je faire pour toi ? Tu peux me demander une recherche Internet.")
            lower.contains("qui es-tu") ->
                reply("Je suis LAUNO, ton assistante Android. Mes fonctions IA avancées sont encore en cours d'intégration.")
            Regex("""^(hey|hé)[ !.?]*$""").matches(lower) -> reply("Je suis là !")
            else -> {
                aiExecutor.execute {
                    val modelFile = qwenModelFile()
                    // Le cache SHA-256 sert au suivi du téléchargement, pas à bloquer
                    // l'utilisation du modèle si Android a modifié la date du fichier.
                    val localReady = modelFile != null && modelFile.isFile &&
                        modelFile.length() > 1_150_000_000L

                    // Le téléphone effectue toute l'inférence. Le PC n'est jamais utilisé comme moteur IA.
                    if (localReady && modelFile != null) {
                        try {
                            val answer = LaunoLlamaRuntime.generate(modelFile.absolutePath, conversation.text.toString().takeLast(6000))
                            runOnUiThread { if (!isFinishing) replyFromEngine("Téléphone • Qwen3 1.7B", answer) }
                            return@execute
                        } catch (e: OutOfMemoryError) {
                            runOnUiThread { if (!isFinishing) reply("La mémoire du téléphone est insuffisante pour charger Qwen3 1.7B. Ferme quelques applications puis réessaie.") }
                            return@execute
                        } catch (e: Exception) {
                            runOnUiThread { if (!isFinishing) reply("Le moteur IA local a rencontré une erreur : ${e.message ?: "erreur inconnue"}.") }
                            return@execute
                        }
                    }
                    runOnUiThread {
                        if (!isFinishing) reply("Qwen3 1.7B n'est pas encore prêt. Vérifie le téléchargement du modèle sur le téléphone.")
                    }
                }
            }        }
    }


    /**
     * Réponses de base disponibles sans PC et sans modèle GGUF.
     * Elles permettent à LAUNO de rester utilisable pendant le téléchargement.
     */
    private fun loadPersonalMemories(): List<String> {
        val raw = prefs.getString("personal_memory_v1", "[]") ?: "[]"
        return try {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf { value -> value.isNotBlank() } }
        } catch (_: Exception) { emptyList() }
    }

    private fun savePersonalMemories(notes: List<String>) {
        val array = org.json.JSONArray()
        notes.take(100).forEach { array.put(it.take(500)) }
        prefs.edit().putString("personal_memory_v1", array.toString()).apply()
    }

    private fun createLaunoNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("launo_alerts", "Notifications LAUNO", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "Rappels et alertes de ton assistante LAUNO." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun sendLaunoNotification(title: String, message: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            appendMessage("LAUNO", "Autorise les notifications Android pour recevoir mes alertes.")
            return
        }
        try {
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, "launo_alerts") else Notification.Builder(this)
            val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(message)
                .setStyle(Notification.BigTextStyle().bigText(message)).setAutoCancel(true).build()
            getSystemService(NotificationManager::class.java).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        } catch (e: Exception) {
            appendMessage("LAUNO", "Impossible d'afficher la notification : ${e.message ?: "erreur inconnue"}.")
        }
    }

    private fun requestCalendarAccess() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            showAgenda()
        } else {
            calendarPermissionLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR))
        }
    }

    private fun showAgenda() {
        try {
            val now = System.currentTimeMillis()
            val builder = StringBuilder("Voici tes prochains rendez-vous :\n\n")
            val projection = arrayOf(
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND,
                CalendarContract.Events.EVENT_LOCATION
            )
            val selection = "${CalendarContract.Events.DTSTART} >= ?"
            val args = arrayOf(now.toString())
            contentResolver.query(
                CalendarContract.Events.CONTENT_URI, projection, selection, args,
                "${CalendarContract.Events.DTSTART} ASC"
            )?.use { cursor ->
                val titleCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.TITLE)
                val startCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.DTSTART)
                val endCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.DTEND)
                val locationCol = cursor.getColumnIndexOrThrow(CalendarContract.Events.EVENT_LOCATION)
                var count = 0
                val format = java.text.SimpleDateFormat("EEEE d MMMM 'à' HH:mm", Locale.FRANCE)
                while (cursor.moveToNext() && count < 10) {
                    count++
                    builder.append("• ").append(cursor.getString(titleCol) ?: "Sans titre")
                        .append(" — ").append(format.format(java.util.Date(cursor.getLong(startCol))))
                    val location = cursor.getString(locationCol)
                    if (!location.isNullOrBlank()) builder.append(" — ").append(location)
                    builder.append("\n")
                }
                if (count == 0) builder.append("Aucun rendez-vous futur trouvé.")
            }
            reply(builder.toString())
        } catch (e: Exception) {
            appendMessage("LAUNO", "Lecture de l'agenda impossible : ${e.message ?: "erreur inconnue"}.")
        }
    }

    private fun openCalendarEventEditor(command: String) {
        val title = command
            .replace(Regex("(?i)^(ajoute|ajouter|mets|met|crée|créer)\\s+(un\\s+)?(rendez-vous|rendez vous)\\s*(dans mon agenda|dans le calendrier)?\\s*"), "")
            .ifBlank { "Rendez-vous" }
        val titleInput = EditText(this).apply { setText(title); hint = "Titre du rendez-vous" }
        val now = java.util.Calendar.getInstance()
        val chosen = java.util.Calendar.getInstance().apply { add(java.util.Calendar.HOUR_OF_DAY, 1); set(java.util.Calendar.MINUTE, 0) }
        val dateButton = Button(this).apply { text = "Date : ${chosen.get(java.util.Calendar.DAY_OF_MONTH)}/${chosen.get(java.util.Calendar.MONTH)+1}/${chosen.get(java.util.Calendar.YEAR)}" }
        val timeButton = Button(this).apply { text = "Heure : ${String.format(Locale.FRANCE, "%02d:%02d", chosen.get(java.util.Calendar.HOUR_OF_DAY), chosen.get(java.util.Calendar.MINUTE))}" }
        dateButton.setOnClickListener {
            DatePickerDialog(this, { _, year, month, day ->
                chosen.set(year, month, day)
                dateButton.text = "Date : $day/${month+1}/$year"
            }, chosen.get(java.util.Calendar.YEAR), chosen.get(java.util.Calendar.MONTH), chosen.get(java.util.Calendar.DAY_OF_MONTH)).show()
        }
        timeButton.setOnClickListener {
            TimePickerDialog(this, { _, hour, minute ->
                chosen.set(java.util.Calendar.HOUR_OF_DAY, hour); chosen.set(java.util.Calendar.MINUTE, minute)
                timeButton.text = "Heure : ${String.format(Locale.FRANCE, "%02d:%02d", hour, minute)}"
            }, chosen.get(java.util.Calendar.HOUR_OF_DAY), chosen.get(java.util.Calendar.MINUTE), true).show()
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 12, 40, 0)
            addView(titleInput); addView(dateButton); addView(timeButton)
            addView(TextView(this@MainActivity).apply { text = "Un rappel sera ajouté 10 minutes avant le rendez-vous." })
        }
        AlertDialog.Builder(this).setTitle("Nouveau rendez-vous LAUNO").setView(panel)
            .setPositiveButton("Enregistrer") { _, _ ->
                saveCalendarEvent(titleInput.text.toString().trim().ifBlank { "Rendez-vous" }, chosen.timeInMillis)
            }
            .setNegativeButton("Annuler", null).show()
    }

    private fun saveCalendarEvent(title: String, startMillis: Long) {
        if (startMillis <= System.currentTimeMillis()) {
            appendMessage("LAUNO", "Choisis une date et une heure dans le futur.")
            return
        }
        try {
            val calendars = contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${CalendarContract.Calendars.VISIBLE}=1",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                "${CalendarContract.Calendars.IS_PRIMARY} DESC"
            )
            val calendarId = calendars?.use { if (it.moveToFirst()) it.getLong(0) else null }
            if (calendarId == null) {
                appendMessage("LAUNO", "Aucun calendrier enregistrable n'est disponible sur ce téléphone. Ajoute ou active un compte calendrier dans les paramètres Android.")
                return
            }
            val endMillis = startMillis + 60L * 60L * 1000L
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.DESCRIPTION, "Ajouté directement par LAUNO")
                put(CalendarContract.Events.DTSTART, startMillis)
                put(CalendarContract.Events.DTEND, endMillis)
                put(CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
                put(CalendarContract.Events.HAS_ALARM, 1)
            }
            val eventUri = contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?: throw IllegalStateException("Android n'a pas créé l'événement")
            val eventId = android.content.ContentUris.parseId(eventUri)
            val reminder = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, 10)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
            val reminderUri = contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, reminder)
            val date = java.text.SimpleDateFormat("EEEE d MMMM 'à' HH:mm", Locale.FRANCE).format(java.util.Date(startMillis))
            appendMessage("LAUNO", if (reminderUri != null) "Rendez-vous « $title » enregistré pour $date. Rappel prévu 10 minutes avant." else "Rendez-vous « $title » enregistré pour $date. Le calendrier n'a pas accepté le rappel automatique.")
        } catch (e: Exception) {
            appendMessage("LAUNO", "Enregistrement du rendez-vous impossible : ${e.message ?: "erreur inconnue"}. Vérifie les autorisations de calendrier.")
        }
    }

    private fun showCallDialog(prefillNumber: String = "") {
        val numberInput = EditText(this).apply {
            hint = "Numéro de téléphone"
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setSingleLine(true)
            setText(prefillNumber)
        }
        AlertDialog.Builder(this)
            .setTitle("Appeler avec LAUNO")
            .setMessage("Vérifie le numéro. Android ouvrira l'application Téléphone ; tu pourras confirmer l'appel.")
            .setView(numberInput)
            .setPositiveButton("Ouvrir le téléphone") { _, _ ->
                val number = numberInput.text.toString().trim()
                if (number.isBlank()) {
                    appendMessage("LAUNO", "Saisis un numéro avant de continuer.")
                    return@setPositiveButton
                }
                try {
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
                } catch (e: Exception) {
                    appendMessage("LAUNO", "Impossible d'ouvrir l'application Téléphone : ${e.message ?: "erreur inconnue"}.")
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }


    private data class InboxSms(val address: String, val sender: String, val body: String, val date: Long)

    private fun resolveSmsSender(number: String): String {
        if (number.isBlank()) return "Expéditeur inconnu"
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } ?: number else number
            } ?: number
        } catch (_: Exception) { number }
    }

    private fun loadRecentSms(limit: Int = 40): List<InboxSms> {
        val items = mutableListOf<InboxSms>()
        contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date"), null, null, "date DESC")?.use { c ->
            val a = c.getColumnIndex("address")
            val b = c.getColumnIndex("body")
            val d = c.getColumnIndex("date")
            while (c.moveToNext() && items.size < limit) {
                val number = if (a >= 0) c.getString(a).orEmpty() else ""
                val body = if (b >= 0) c.getString(b).orEmpty() else ""
                val date = if (d >= 0) c.getLong(d) else 0L
                items.add(InboxSms(number, resolveSmsSender(number), body, date))
            }
        }
        return items
    }

    private fun showSmsConversations() {
        try {
            val messages = loadRecentSms()
            if (messages.isEmpty()) { reply("Tu n'as aucun SMS reçu."); return }
            val conversations = messages.distinctBy { it.address }
            val labels = conversations.map { sms ->
                val date = java.text.SimpleDateFormat("dd/MM à HH:mm", Locale.FRANCE).format(java.util.Date(sms.date))
                "${sms.sender} — $date\n${sms.body.take(120)}"
            }
            AlertDialog.Builder(this).setTitle("Conversations SMS").setItems(labels.toTypedArray()) { _, index ->
                val selected = conversations[index]
                val detail = messages.filter { it.address == selected.address }.reversed().joinToString("\n\n") { sms ->
                    val date = java.text.SimpleDateFormat("dd/MM à HH:mm", Locale.FRANCE).format(java.util.Date(sms.date))
                    "$date — ${sms.sender}:\n${sms.body}"
                }
                AlertDialog.Builder(this).setTitle("SMS • ${selected.sender}").setMessage(detail)
                    .setPositiveButton("Lire à voix haute") { _, _ ->
                        appendMessage("LAUNO", detail)
                        speakAsLauno(detail, "launo_sms_thread")
                    }
                    .setNegativeButton("Fermer", null).show()
            }.setNegativeButton("Fermer", null).show()
            appendMessage("LAUNO", "${conversations.size} conversation(s) SMS trouvée(s).")
        } catch (e: Exception) {
            appendMessage("LAUNO", "Lecture des SMS impossible : ${e.message ?: "erreur inconnue"}.")
        }
    }

    private fun readLatestSmsAloud() {
        try {
            val sms = loadRecentSms(1).firstOrNull()
            if (sms == null) { reply("Tu n'as aucun SMS reçu."); return }
            val date = java.text.SimpleDateFormat("EEEE d MMMM à HH:mm", Locale.FRANCE).format(java.util.Date(sms.date))
            val spoken = "Dernier SMS reçu de ${sms.sender}, le $date. ${sms.body}"
            appendMessage("LAUNO", spoken)
            speakAsLauno(spoken, "launo_latest_sms")
        } catch (e: Exception) {
            appendMessage("LAUNO", "Impossible de lire le dernier SMS : ${e.message ?: "erreur inconnue"}.")
        }
    }


    private fun registerSmsObserver() {
        if (smsObserver != null || ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return
        smsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                uiHandler.postDelayed({
                    if (isFinishing || isDestroyed) return@postDelayed
                    try {
                        val sms = loadRecentSms(1).firstOrNull() ?: return@postDelayed
                        val key = "${sms.address}|${sms.date}|${sms.body}"
                        if (key == lastObservedSmsKey) return@postDelayed
                        lastObservedSmsKey = key
                        val announcement = "Nouveau SMS reçu de ${sms.sender}. Dis « lis le message » si tu veux que je te le lise."
                        appendMessage("LAUNO", announcement)
                        speakAsLauno(announcement, "launo_new_sms")
                    } catch (_: Exception) { }
                }, 700L)
            }
        }
        contentResolver.registerContentObserver(Uri.parse("content://sms/inbox"), true, smsObserver!!)
    }

    private fun unregisterSmsObserver() {
        smsObserver?.let { contentResolver.unregisterContentObserver(it) }
        smsObserver = null
    }

    override fun onResume() {
        super.onResume()
        registerSmsObserver()
    }

    override fun onPause() {
        unregisterSmsObserver()
        super.onPause()
    }

    private fun showSmsComposer(prefillNumber: String = "", initialBody: String = "") {
        val numberInput = EditText(this).apply {
            hint = "Numéro du destinataire"
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setSingleLine(true)
            setText(prefillNumber)
        }
        val messageInput = EditText(this).apply {
            hint = "Ton message"
            minLines = 3
            maxLines = 5
            setText(initialBody)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 8, 36, 0)
            addView(numberInput)
            addView(messageInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Préparer un SMS")
            .setMessage("Vérifie le destinataire et le texte. Android ouvrira ton application SMS ; tu devras appuyer toi-même sur Envoyer.")
            .setView(panel)
            .setPositiveButton("Ouvrir les SMS") { _, _ ->
                val number = numberInput.text.toString().trim()
                val body = messageInput.text.toString().trim()
                if (number.isBlank() || body.isBlank()) {
                    appendMessage("LAUNO", "Indique un numéro et un message avant de continuer.")
                    return@setPositiveButton
                }
                try {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))).apply {
                        putExtra("sms_body", body)
                    }
                    startActivity(intent)
                } catch (e: Exception) {
                    appendMessage("LAUNO", "Impossible d'ouvrir l'application SMS : ${e.message ?: "erreur inconnue"}.")
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private data class LaunoContact(val name: String, val number: String)

    private fun requestContactAction(name: String, action: String, body: String = "") {
        if (name.isBlank()) {
            appendMessage("LAUNO", "Dis-moi le nom du contact, par exemple : « appelle maman » ou « envoie un SMS à maman : coucou ».")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            resolveContactAndContinue(name, action, body)
        } else {
            pendingContactName = name
            pendingContactAction = action
            pendingContactBody = body
            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    private fun resolveContactAndContinue(name: String, action: String, body: String) {
        val matches = mutableListOf<LaunoContact>()
        try {
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, selection, arrayOf("%$name%"),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC")?.use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val contactName = cursor.getString(nameIndex).orEmpty()
                    val number = cursor.getString(numberIndex).orEmpty()
                    if (number.isNotBlank() && matches.none { it.number == number }) matches.add(LaunoContact(contactName, number))
                }
            }
        } catch (e: Exception) {
            appendMessage("LAUNO", "Impossible de lire les contacts : ${e.message ?: "erreur inconnue"}.")
            return
        }
        when (matches.size) {
            0 -> reply("Aucun numéro trouvé pour $name. Vérifie tes contacts.")
            1 -> continueContactAction(matches.first(), action, body)
            else -> {
                pendingContactChoices = matches
                pendingChoiceAction = action
                pendingChoiceBody = body
                val choices = matches.mapIndexed { index, contact -> "${index + 1}. ${contact.name} — ${contact.number}" }
                val prompt = "Plusieurs contacts correspondent. Dis le numéro à choisir : " + choices.joinToString(". ")
                appendMessage("LAUNO", prompt)
                speakAsLauno(prompt, "launo_contact_choices")
            }
        }
    }

    private fun continueContactAction(contact: LaunoContact, action: String, body: String) {
        if (action == "call") {
            pendingCallContact = contact
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) placeCall(contact)
            else callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
        } else {
            pendingSmsContact = contact
            if (body.isNotBlank()) {
                pendingSmsBody = body
                awaitingSmsConfirmation = true
                val prompt = "Je vais envoyer à " + contact.name + " : " + body + ". Dis oui pour envoyer ou non pour annuler."
                appendMessage("LAUNO", prompt)
                speakAsLauno(prompt, "launo_sms_confirm")
            } else {
                awaitingSmsBody = true
                val prompt = "Quel message veux-tu envoyer à " + contact.name + " ?"
                appendMessage("LAUNO", prompt)
                speakAsLauno(prompt, "launo_sms_body")
            }
        }
    }

    private fun placeCall(contact: LaunoContact) {
        // Appel direct après la demande vocale et l'autorisation Android CALL_PHONE.
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                pendingCallContact = contact
                callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
                return
            }
            val intent = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", contact.number, null))
            if (intent.resolveActivity(packageManager) == null) {
                appendMessage("LAUNO", "Aucune application Téléphone compatible n'est disponible.")
                return
            }
            startActivity(intent)
            appendMessage("LAUNO", "J'appelle " + contact.name + ".")
            pendingCallContact = null
        } catch (e: Exception) {
            pendingCallContact = null
            appendMessage("LAUNO", "Impossible de lancer l'appel : " + (e.message ?: "erreur inconnue"))
        }
    }

    private val callPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val contact = pendingCallContact
        if (granted && contact != null) placeCall(contact)
        else { pendingCallContact = null; appendMessage("LAUNO", "Permission d'appel refusée. Aucun appel lancé.") }
    }

    private val smsPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) sendPendingSmsNow()
        else { clearPendingSms(); appendMessage("LAUNO", "Permission SMS refusée. Aucun message envoyé.") }
    }

    private fun sendPendingSms() {
        if (pendingSmsContact == null || pendingSmsBody.isBlank()) { clearPendingSms(); reply("SMS incomplet. Annulation."); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) sendPendingSmsNow()
        else smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
    }

    private fun sendPendingSmsNow() {
        val contact = pendingSmsContact ?: return
        val body = pendingSmsBody
        try {
            // Envoi réel depuis LAUNO après confirmation vocale explicite « oui ».
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
                return
            }
            val manager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
            } else SmsManager.getDefault()
            val parts = manager.divideMessage(body)
            if (parts.size > 1) manager.sendMultipartTextMessage(contact.number, null, parts, null, null)
            else manager.sendTextMessage(contact.number, null, body, null, null)
            appendMessage("LAUNO", "Demande d'envoi du SMS transmise à Android pour " + contact.name + ".")
            speakAsLauno("J'ai envoyé le SMS à " + contact.name + ".", "launo_sms_sent")
            clearPendingSms()
        } catch (e: Exception) {
            appendMessage("LAUNO", "Échec de l'envoi du SMS : " + (e.message ?: "erreur inconnue"))
            clearPendingSms()
        }
    }

    private fun clearPendingSms() {
        pendingSmsContact = null
        pendingSmsBody = ""
        awaitingSmsBody = false
        awaitingSmsConfirmation = false
    }

    private fun offlineReply(raw: String): String {
        val value = raw.lowercase(Locale.FRENCH).trim()
        return when {
            value.contains("bonjour") || value.contains("salut") || value.contains("coucou") ->
                "Bonjour ! Je suis là. Mon mode intelligent est encore en préparation, mais je peux déjà répondre aux demandes simples."
            value.contains("comment vas-tu") || value.contains("ça va") || value.contains("ca va") ->
                "Je vais bien, merci ! Et toi ?"
            value.contains("qui es-tu") || value.contains("ton nom") ->
                "Je suis LAUNO, ton assistante vocale."
            value.contains("quelle heure") || value.contains("heure est-il") ->
                "Je ne peux pas lire l'heure pour le moment. Active l'accès à l'horloge de ton téléphone."
            value.contains("aide") || value.contains("que peux-tu faire") ->
                "Je peux écouter ta voix, répondre aux salutations et lancer une recherche Internet. Pour les conversations avancées, termine le téléchargement du modèle local Qwen3."
            else ->
                "Je t'ai entendue. Pour répondre à cette demande, j'ai besoin du modèle local Qwen3. Tu peux continuer à utiliser mes fonctions simples pendant ce temps."
        }
    }

    private fun speakAsLauno(message: String, utteranceId: String) {
        // Coupe proprement l'écoute pendant la synthèse pour éviter l'auto-détection de la voix de LAUNO.
        launoSpeaking = true
        restartGeneration++
        restartingListening = false
        listeningStarting = false
        speechStartToken++
        stopFilteredAudioInput()
        try { speechRecognizer?.cancel() } catch (_: Exception) { }
        listeningActive = false
        face.setSpeaking(true)
        if ((prefs.getString("launo_voice_engine", "neural") ?: "neural") == "neural" && LaunoNeuralVoice.isReady()) {
            val started = LaunoNeuralVoice.speak(message) { success ->
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        if (success) {
                            face.setSpeaking(false)
                            launoSpeaking = false
                            scheduleListeningRestart(700L)
                        } else {
                            appendMessage("LAUNO", "La voix neuronale n'a pas pu produire de son : ${LaunoNeuralVoice.lastError()}. Je tente le moteur vocal de secours.")
                            speakWithAndroidFallback(message, utteranceId)
                        }
                    }
                }
            }
            if (started) return
        }
        speakWithAndroidFallback(message, utteranceId)
    }

    private fun speakWithAndroidFallback(message: String, utteranceId: String) {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                runOnUiThread { if (!isFinishing) face.setSpeaking(true) }
            }
            override fun onDone(id: String?) {
                runOnUiThread {
                    if (!isFinishing) {
                        face.setSpeaking(false)
                        launoSpeaking = false
                        scheduleListeningRestart(700L)
                    }
                }
            }
            @Deprecated("Deprecated in Android API")
            override fun onError(id: String?) {
                runOnUiThread {
                    if (!isFinishing) {
                        face.setSpeaking(false)
                        launoSpeaking = false
                        appendMessage("LAUNO", "Le moteur vocal de secours n'a pas réussi à lire le texte. Vérifie le volume multimédia et la synthèse vocale Android.")
                        scheduleListeningRestart(1000L)
                    }
                }
            }
            override fun onError(id: String?, errorCode: Int) = onError(id)
        })
        val result = tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR || result == null) {
            face.setSpeaking(false)
            launoSpeaking = false
            appendMessage("LAUNO", "Impossible de démarrer la lecture audio. Vérifie le volume multimédia et le moteur vocal Android.")
            scheduleListeningRestart(1000L)
        }
    }

    private fun replyFromEngine(engine: String, message: String) {
        appendMessage("LAUNO [$engine]", message)
        speakAsLauno(message, "launo_reply_" + engine)
    }

    private fun requestMusicLibrary() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) openMusicLibrary() else musicPermissionLauncher.launch(permission)
    }

    private fun openMusicLibrary() {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
        val tracks = mutableListOf<Pair<Uri, String>>()
        try {
            contentResolver.query(collection, projection, "\${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Titre inconnu"
                    val artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Artiste inconnu"
                    tracks.add(Uri.withAppendedPath(collection, id.toString()) to "$title — $artist")
                }
            }
            if (tracks.isEmpty()) { reply("Je n'ai trouvé aucun morceau."); return }
            musicTracks = tracks
            musicIndex = -1
            playNextTrack()
            appendMessage("LAUNO", "Lecture aléatoire activée : \${tracks.size} morceaux. Dis pause, reprends, suivant ou précédent.")
        } catch (e: Exception) { appendMessage("LAUNO", "Impossible de scanner la musique : ${e.message ?: "erreur inconnue"}.") }
    }

    private fun playTrack(index: Int) {
        if (musicTracks.isEmpty()) { requestMusicLibrary(); return }
        musicIndex = index.coerceIn(0, musicTracks.lastIndex)
        try {
            musicPlayer?.release()
            musicPlayer = MediaPlayer().apply {
                setDataSource(this@MainActivity, musicTracks[musicIndex].first)
                setOnPreparedListener { it.start(); reply("Lecture : \${musicTracks[musicIndex].second}") }
                setOnCompletionListener { playNextTrack() }
                setOnErrorListener { _, _, _ -> playNextTrack(); true }
                prepareAsync()
            }
        } catch (e: Exception) { reply("Erreur de lecture : ${e.message ?: "inconnue"}") }
    }

    private fun playNextTrack() {
        if (musicTracks.isEmpty()) { requestMusicLibrary(); return }
        val candidates = musicTracks.indices.filter { it != musicIndex }
        playTrack(if (candidates.isEmpty()) 0 else candidates.random())
    }

    private fun playPreviousTrack() {
        if (musicTracks.isEmpty()) { requestMusicLibrary(); return }
        playTrack(if (musicIndex <= 0) musicTracks.lastIndex else musicIndex - 1)
    }

    private fun launchInstalledApp(query: String) {
        if (query.isBlank()) { reply("Quelle application veux-tu ouvrir ?"); return }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val match = packageManager.queryIntentActivities(launcher, 0).firstOrNull {
            it.loadLabel(packageManager).toString().contains(query, true) || it.activityInfo.packageName.contains(query, true)
        }
        if (match == null) { reply("Je ne trouve pas l'application « $query »."); return }
        val intent = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName)
        if (intent == null) reply("Android ne permet pas de lancer cette application.")
        else try { startActivity(intent); reply("J'ouvre \${match.loadLabel(packageManager)}.") }
        catch (e: Exception) { reply("Impossible d'ouvrir l'application : ${e.message ?: "erreur Android"}") }
    }

    private fun showLaunoVoiceSettings() {
        val voices = tts?.voices?.filter { it.locale.language.equals("fr", true) }
            ?.sortedWith(compareBy<android.speech.tts.Voice> { it.isNetworkConnectionRequired }
                .thenByDescending { it.quality }.thenBy { it.name }) ?: emptyList()
        val voiceNames = voices.map { it.name + if (it.isNetworkConnectionRequired) " • Internet" else " • hors ligne" }.toTypedArray()
        val savedVoice = prefs.getString("launo_android_voice_name", "") ?: ""
        val selectedVoice = voices.indexOfFirst { it.name == savedVoice }.let { if (it >= 0) it else 0 }
        val engineItems = arrayOf("Voix neuronale LAUNO (Piper)", "Moteur vocal Android")
        val currentEngine = prefs.getString("launo_voice_engine", "neural") ?: "neural"
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 12, 36, 0) }
        panel.addView(TextView(this).apply { text = "MOTEUR VOCAL"; textSize = 13f; setPadding(0, 8, 0, 6) })
        val engineSpinner = android.widget.Spinner(this)
        engineSpinner.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, engineItems)
        engineSpinner.setSelection(if (currentEngine == "android") 1 else 0)
        panel.addView(engineSpinner)
        panel.addView(TextView(this).apply { text = "MODÈLE / VOIX"; textSize = 13f; setPadding(0, 18, 0, 6) })
        val modelItems = if (voiceNames.isEmpty()) arrayOf("Piper français SIWIS medium", "Aucune voix française Android détectée") else arrayOf("Piper français SIWIS medium") + voiceNames
        val modelSpinner = android.widget.Spinner(this)
        modelSpinner.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, modelItems)
        modelSpinner.setSelection(if (currentEngine == "android") (selectedVoice + 1).coerceAtMost(modelItems.lastIndex) else 0)
        panel.addView(modelSpinner)
        engineSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                modelSpinner.setSelection(if (position == 0) 0 else (selectedVoice + 1).coerceAtMost(modelItems.lastIndex))
            }
        }
        panel.addView(TextView(this).apply {
            text = if (LaunoNeuralVoice.isReady()) "Piper : moteur chargé" else "Piper : modèle non chargé — " + LaunoNeuralVoice.lastError().ifBlank { "téléchargement ou installation nécessaire" }
            textSize = 12f; setPadding(0, 14, 0, 4)
        })
        AlertDialog.Builder(this).setTitle("Voix de LAUNO").setView(panel)
            .setPositiveButton("Enregistrer") { _, _ ->
                val engine = if (engineSpinner.selectedItemPosition == 0) "neural" else "android"
                val chosen = voices.getOrNull((modelSpinner.selectedItemPosition - 1).coerceAtLeast(0))
                prefs.edit().putString("launo_voice_engine", engine)
                    .putString("launo_android_voice_name", if (chosen != null) chosen.name else "").apply()
                if (engine == "android" && chosen != null) try { tts?.voice = chosen } catch (_: Exception) { }
                appendMessage("LAUNO", if (engine == "neural") "Moteur Piper sélectionné : modèle français SIWIS medium." else "Moteur Android sélectionné : " + (chosen?.name ?: "voix française par défaut") + ".")
            }
            .setNeutralButton("Tester la voix") { _, _ ->
                val engine = if (engineSpinner.selectedItemPosition == 0) "neural" else "android"
                val chosen = voices.getOrNull((modelSpinner.selectedItemPosition - 1).coerceAtLeast(0))
                prefs.edit().putString("launo_voice_engine", engine)
                    .putString("launo_android_voice_name", if (chosen != null) chosen.name else "").apply()
                if (engine == "android" && chosen != null) try { tts?.voice = chosen } catch (_: Exception) { }
                speakAsLauno("Bonjour, je suis LAUNO. Voici un test de ma voix.", "launo_voice_test")
            }
            .setNegativeButton("Réparer / télécharger Piper") { _, _ ->
                Thread {
                    val ready = LaunoNeuralVoice.loadInstalled(this)
                    runOnUiThread {
                        if (ready) appendMessage("LAUNO", "Le modèle Piper est déjà installé et chargé.")
                        else { appendMessage("LAUNO", "Le modèle Piper n'est pas installé. Je relance son téléchargement."); enqueueLaunoVoiceDownload() }
                    }
                }.start()
            }
            .show()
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
                appendMessage("LAUNO", "Serveur PC enregistré : $url. Le téléphone reste le moteur IA principal ; le PC est réservé à la synchronisation.")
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
        val cleanQuery = query.trim().take(300)
        if (cleanQuery.isBlank()) {
            reply("Dis-moi ce que tu veux rechercher sur Internet.")
            return
        }
        appendMessage("LAUNO", "Je recherche sur le Web : $cleanQuery")
        webExecutor.execute {
            val result = try {
                com.darko44.launo.ai.LaunoWebSearch.search(cleanQuery)
            } catch (e: Exception) {
                "La recherche Web a échoué : ${e.message ?: "connexion indisponible"}. Vérifie Internet puis réessaie."
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) appendMessage("LAUNO – Recherche Web", result)
            }
        }
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            appendMessage("LAUNO", "Aucun service de reconnaissance vocale n'est disponible sur ce téléphone.")
            return
        }
        if (userStoppedListening || launoSpeaking || listeningActive || listeningStarting || restartingListening || isFinishing || isDestroyed) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            appendMessage("LAUNO", "Autorise le microphone dans les paramètres Android pour utiliser la voix.")
            return
        }
        if (speechRecognizer == null) {
            speechRecognizer = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                } else {
                    val services = packageManager.queryIntentServices(
                        Intent(RecognitionService.SERVICE_INTERFACE),
                        PackageManager.GET_META_DATA
                    )
                    val selectedService = services.firstOrNull {
                        it.serviceInfo?.packageName == "com.google.android.googlequicksearchbox"
                    }?.serviceInfo ?: services.firstOrNull {
                        it.serviceInfo != null && it.serviceInfo.exported
                    }?.serviceInfo
                    if (selectedService == null) {
                        updateWebVoiceState(false, "Aucun moteur vocal Android disponible.")
                        appendMessage("LAUNO", "Aucun moteur de reconnaissance vocale n'est installé. Active la reconnaissance vocale Google dans les paramètres Android.")
                        return
                    }
                    SpeechRecognizer.createSpeechRecognizer(
                        this, ComponentName(selectedService.packageName, selectedService.name)
                    )
                }
            } catch (e: Exception) {
                appendMessage("LAUNO", "Impossible d'initialiser la reconnaissance vocale : " + (e.message ?: "erreur inconnue"))
                null
            }
            if (speechRecognizer == null) return
        }
        speechRecognizer?.also { recognizer ->
            recognizer.setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    speechStartToken++
                    listeningStarting = false
                    listeningActive = true
                    restartingListening = false
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            micButton.text = "🎙"
                            updateWebVoiceState(true, "Je t'écoute — dis « Launo », « Lono » ou « Nono ».")
                        }
                    }
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    listeningActive = false
                    listeningStarting = false
                    stopFilteredAudioInput()
                    runOnUiThread { if (!isFinishing) { micButton.text = "🎙"; updateWebVoiceState(false, "Traitement vocal…") } }
                }
                override fun onError(error: Int) {
                    listeningActive = false
                    listeningStarting = false
                    stopFilteredAudioInput()
                    val reason = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "erreur audio"
                        SpeechRecognizer.ERROR_CLIENT -> "service vocal interrompu"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permission microphone refusée"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "réseau indisponible"
                        SpeechRecognizer.ERROR_NO_MATCH -> "je n'ai pas compris"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "service vocal occupé"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "aucune parole détectée"
                        else -> "erreur vocale $error"
                    }
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            micButton.text = "🎙"
                            updateWebVoiceState(false, "Microphone : $reason. Je relance l'écoute…")
                        }
                    }
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        updateWebVoiceState(false, "Autorisation du microphone nécessaire.")
                        return
                    }
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        scheduleListeningRestart(3500L)
                    } else {
                        consecutiveSpeechErrors = (consecutiveSpeechErrors + 1).coerceAtMost(5)
                        val delay = when (error) {
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 4500L
                            SpeechRecognizer.ERROR_NO_MATCH -> 2200L
                            SpeechRecognizer.ERROR_CLIENT -> 5000L
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 6000L
                            else -> (2500L + consecutiveSpeechErrors * 700L).coerceAtMost(6000L)
                        }
                        scheduleListeningRestart(delay)
                    }
                }
                override fun onResults(results: Bundle?) {
                    listeningActive = false
                    stopFilteredAudioInput()
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    val expected = acceptNextSpeech || awaitingSmsBody || awaitingSmsConfirmation ||
                        pendingContactChoices.isNotEmpty()
                    acceptNextSpeech = false
                    consecutiveSpeechErrors = 0
                    if (!text.isNullOrBlank() && (expected || WakeWordMatcher.containsWakeWord(text))) {
                        val command = WakeWordMatcher.removeWakeWord(text.replace(Regex("(?i)^\\s*(hey|hé)\\b[,\\s]*"), ""))
                        if (command.isBlank()) {
                            acceptNextSpeech = true
                            reply("Oui, je t'écoute.")
                        } else handleMessage(command)
                    } else {
                        scheduleListeningRestart(900L)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val heard = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!heard.isNullOrBlank()) {
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                updateWebVoiceState(true, "J'entends : " + heard.take(90))
                            }
                        }
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            }
            try {
                // Android 13+ lets us supply a filtered PCM stream to SpeechRecognizer.
                // Older Android versions keep their normal microphone path.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    try {
                        stopFilteredAudioInput()
                        val filtered = FilteredAudioInput.create(this)
                        filteredAudioInput = filtered
                        filtered.start()
                        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, filtered.recognizerInput)
                        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, FilteredAudioInput.SAMPLE_RATE)
                        updateWebVoiceState(false, "Microphone actif — réduction du bruit ambiant…")
                    } catch (filterError: Exception) {
                        stopFilteredAudioInput()
                        appendMessage("LAUNO", "Le filtre micro n'est pas disponible sur cet appareil : ${filterError.message ?: "filtre indisponible"}. J'utilise le microphone Android standard.")
                    }
                }
                val startToken = ++speechStartToken
                listeningStarting = true
                if (filteredAudioInput == null) updateWebVoiceState(false, "Connexion au service vocal Android…")
                recognizer.startListening(intent)
                window.decorView.postDelayed({
                    if (startToken == speechStartToken && !listeningActive && !isFinishing && !isDestroyed) {
                        listeningActive = false
                        listeningStarting = false
                        restartingListening = false
                        try { recognizer.cancel(); recognizer.destroy() } catch (_: Exception) {}
                        speechRecognizer = null
                        updateWebVoiceState(false, "Le service vocal Android ne répond pas. Vérifie Google/Reconnaissance vocale dans les paramètres.")
                        appendMessage("LAUNO", "Le service vocal Android met trop de temps à démarrer. Vérifie que la reconnaissance vocale Google est installée et activée, puis réessaie.")
                    }
                }, 8000L)
            } catch (e: Exception) {
                speechStartToken++
                listeningActive = false
                listeningStarting = false
                restartingListening = false
                val reason = e.message ?: "service vocal indisponible"
                updateWebVoiceState(false, "Impossible de démarrer le microphone : $reason")
                appendMessage("LAUNO", "Impossible de démarrer l'écoute vocale : $reason. Vérifie le service de reconnaissance vocale Android.")
            }
        }
    }

    /**
     * Reprise unique et temporisée : évite les boucles de relance du micro
     * quand Android renvoie plusieurs callbacks de fin/erreur rapprochés.
     */
    private fun scheduleListeningRestart(delayMs: Long) {
        if (userStoppedListening || launoSpeaking || isFinishing || isDestroyed) return
        restartGeneration++
        val generation = restartGeneration
        restartingListening = true
        uiHandler.postDelayed({
            if (generation != restartGeneration) return@postDelayed
            restartingListening = false
            if (!userStoppedListening && !launoSpeaking && !isFinishing && !isDestroyed &&
                !listeningActive && !listeningStarting) {
                startListening()
            }
        }, delayMs.coerceAtLeast(800L))
    }

    private fun stopFilteredAudioInput() {
        val active = filteredAudioInput
        filteredAudioInput = null
        try { active?.stop() } catch (_: Exception) { }
    }

    private fun reply(message: String) {
        if (::micButton.isInitialized) micButton.text = "🎙"
        appendMessage("LAUNO", message)
        speakAsLauno(message, "launo_reply")
    }

    private fun confirmClearConversation() {
        AlertDialog.Builder(this)
            .setTitle("Supprimer la conversation ?")
            .setMessage("Cela effacera l'historique affiché et enregistré sur ce téléphone. Cette action est irréversible.")
            .setPositiveButton("Supprimer") { _, _ ->
                val welcome = "LAUNO : Bonjour ! Je suis LAUNO. Tu peux discuter hors ligne avec mon IA locale, utiliser ma voix ou rechercher sur Internet."
                conversation.text = welcome
                prefs.edit().putString("history", welcome).apply()
                showChat()
                input.setText("")
                scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showChat() {
        if (!::launoWebView.isInitialized || isFinishing || isDestroyed) return
        val safe = org.json.JSONObject.quote(conversation.text.toString().takeLast(6000))
        launoWebView.post { launoWebView.evaluateJavascript("window.LaunoUI&&LaunoUI.chat($safe)", null) }
    }

    private fun appendMessage(who: String, message: String) {
        conversation.append("\n\n$who : $message")
        prefs.edit().putString("history", conversation.text.toString()).apply()
        showChat()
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
        if (status == TextToSpeech.SUCCESS) {
            val frenchLocale = Locale("fr", "FR")
            val languageResult = tts?.setLanguage(frenchLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED
            ttsReady = languageResult != TextToSpeech.LANG_MISSING_DATA && languageResult != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) {
                // Privilégie une voix française téléchargée, utilisable hors ligne.
                val frenchVoice = tts?.voices
                    ?.filter { it.locale.language.equals("fr", ignoreCase = true) }
                    ?.sortedWith(compareBy<android.speech.tts.Voice> { it.isNetworkConnectionRequired }
                        .thenByDescending { it.quality }
                        .thenBy { !it.locale.country.equals("FR", ignoreCase = true) })
                    ?.firstOrNull()
                val savedVoiceName = prefs.getString("launo_android_voice_name", "") ?: ""
                val savedVoice = tts?.voices?.firstOrNull { it.name == savedVoiceName && it.locale.language.equals("fr", true) }
                if (savedVoice != null) tts?.voice = savedVoice else if (frenchVoice != null) tts?.voice = frenchVoice
                tts?.setSpeechRate(0.96f)
                tts?.setPitch(1.04f)
            }
            if (ttsReady && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startListening()
            } else if (!ttsReady) {
                runOnUiThread {
                    if (!isFinishing) {
                        appendMessage("LAUNO", "Aucune voix française n'est installée. Ouvre les paramètres Android > Système > Langues et saisie > Synthèse vocale, puis télécharge une voix française.")
                        try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) } catch (_: Exception) {
                            try { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) { }
                        }
                    }
                }
            }
        } else {
            runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "Le moteur vocal Android n'a pas démarré.") }
        }
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        listeningActive = false
        listeningStarting = false
        restartingListening = false
        restartGeneration++
        launoSpeaking = false
        speechStartToken++
        stopFilteredAudioInput()
        LaunoNeuralVoice.stop()
        try { musicPlayer?.release() } catch (_: Exception) { }
        musicPlayer = null
        speechRecognizer?.destroy()
        speechRecognizer = null
        if (downloadReceiverRegistered) unregisterReceiver(qwenDownloadReceiver)
        webExecutor.shutdownNow()
        aiExecutor.shutdownNow()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
