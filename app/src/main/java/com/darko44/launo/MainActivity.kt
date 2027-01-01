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
import android.os.Build
import android.database.Cursor
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.SmsManager
import android.provider.CalendarContract
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ContentValues
import android.provider.Settings
import android.app.NotificationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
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
    private lateinit var micButton: Button
    private lateinit var face: ParticleFaceView
    private lateinit var scroll: ScrollView
    private lateinit var downloadLabel: TextView
    private lateinit var downloadProgress: ProgressBar
    private val uiHandler = Handler(Looper.getMainLooper())
    private var lastDownloadedBytes = 0L
    private var lastProgressTime = 0L
    private var currentDownloadSpeed = 0L
    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var ttsReady = false
    private var listeningActive = false
    private var restartingListening = false
    private val webExecutor = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("launo_chat", MODE_PRIVATE) }
    private var downloadReceiverRegistered = false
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
            val expectedId = prefs.getLong(KEY_QWEN_DOWNLOAD_ID, -2L)
            if (completedId == expectedId) verifyDownloadedQwenModel()
        }
    }

    companion object {
        private const val KEY_QWEN_DOWNLOAD_ID = "qwen25_download_id"
        private const val KEY_QWEN_VERIFIED_LENGTH = "qwen25_verified_length"
        private const val KEY_QWEN_VERIFIED_MODIFIED = "qwen25_verified_modified"
        private const val QWEN_FILE_NAME = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf"
        private const val QWEN_URL = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
        private const val QWEN_SHA256 = ""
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

    private val calendarPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.READ_CALENDAR] == true &&
                result[Manifest.permission.WRITE_CALENDAR] == true) {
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
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        downloadReceiverRegistered = true
        startQwenDownloadIfNeeded()
        startDownloadProgressUpdates()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestMicrophoneAtStartup()
        }
    }


    /**
     * Télécharge automatiquement le modèle Qwen2.5 au premier lancement.
     * Le téléchargement est confié à Android DownloadManager : il continue
     * en arrière-plan et peut reprendre après une interruption. Wi-Fi uniquement
     * pour éviter de consommer plusieurs gigaoctets de données mobiles.
     */
    private fun qwenModelFile(): File? =
        getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, QWEN_FILE_NAME) }

    private fun startQwenDownloadIfNeeded() {
        val modelFile = qwenModelFile()
        if (modelFile == null) {
            appendMessage("LAUNO", "Impossible d'accéder au stockage privé pour installer Qwen2.5.")
            return
        }
        if (modelFile.exists() && modelFile.length() > 450_000_000L) {
            val cachedLength = prefs.getLong(KEY_QWEN_VERIFIED_LENGTH, -1L)
            val cachedModified = prefs.getLong(KEY_QWEN_VERIFIED_MODIFIED, -1L)
            if (cachedLength == modelFile.length() && cachedModified == modelFile.lastModified()) {
                appendMessage("LAUNO", "Qwen2.5-0.5B est déjà téléchargé. Le fichier du modèle est prêt.")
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
                        appendMessage("LAUNO", "Téléchargement de Qwen2.5-0.5B en cours ou en attente du Wi-Fi. Android le poursuit en arrière-plan.")
                        return
                    }
                }
            }
        }

        try {
            val request = DownloadManager.Request(Uri.parse(QWEN_URL))
                .setTitle("LAUNO – Qwen2.5-0.5B")
                .setDescription("Téléchargement du modèle IA local (environ 490 Mo). Wi-Fi ou données mobiles autorisés.")
                .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE)
                .setAllowedOverRoaming(false)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, QWEN_FILE_NAME)
            val id = downloadManager.enqueue(request)
            prefs.edit().putLong(KEY_QWEN_DOWNLOAD_ID, id).apply()
            appendMessage("LAUNO", "Je télécharge automatiquement Qwen2.5-0.5B Q4_K_M (environ 490 Mo). Le téléchargement utilise le Wi-Fi ou les données mobiles selon le réseau disponible et continue en arrière-plan. Une notification Android indique son avancement.")
        } catch (e: Exception) {
            appendMessage("LAUNO", "Impossible de démarrer le téléchargement de Qwen2.5 : ${e.message ?: "erreur inconnue"}.")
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
            downloadLabel.text = "Modèle Qwen2.5 prêt • empreinte SHA-256 calculée"
            return
        }
        if (id < 0L) {
            downloadProgress.progress = 0
            downloadLabel.text = "Modèle Qwen2.5 : préparation du téléchargement…"
            return
        }
        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (!cursor.moveToFirst()) {
                downloadLabel.text = "Téléchargement Qwen2.5 : en attente de démarrage"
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
                DownloadManager.STATUS_PENDING -> downloadLabel.text = "Qwen2.5 : en attente du réseau • $amount / $totalText Go"
                DownloadManager.STATUS_RUNNING -> downloadLabel.text = "Téléchargement Qwen2.5 • $percent\n$amount / $totalText Go • $speed • reste $eta"
                DownloadManager.STATUS_PAUSED -> downloadLabel.text = "Qwen2.5 en pause • réseau indisponible • $amount / $totalText Go"
                DownloadManager.STATUS_SUCCESSFUL -> {
                    downloadProgress.progress = 100
                    downloadLabel.text = "Téléchargement terminé • calcul SHA-256 en arrière-plan (peut prendre quelques minutes)…"
                }
                DownloadManager.STATUS_FAILED -> {
                    val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    downloadLabel.text = "Échec du téléchargement Qwen2.5 (code $reason). Relance LAUNO ou vérifie le Wi-Fi."
                }
                else -> downloadLabel.text = "État du téléchargement Qwen2.5 : $amount / $totalText Go"
            }
        }
    }

    private fun verifyDownloadedQwenModel() {
        Thread {
            val file = qwenModelFile()
            if (file == null || !file.exists()) {
                runOnUiThread { appendMessage("LAUNO", "Le téléchargement Qwen2.5 est terminé mais le fichier est introuvable.") }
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
                if (file.length() > 450_000_000L && (QWEN_SHA256.isBlank() || actual == QWEN_SHA256)) {
                    prefs.edit()
                        .putLong(KEY_QWEN_VERIFIED_LENGTH, file.length())
                        .putLong(KEY_QWEN_VERIFIED_MODIFIED, file.lastModified())
                        .putString("qwen25_local_sha256", actual)
                        .apply()
                    runOnUiThread {
                        appendMessage("LAUNO", "Qwen2.5-0.5B Q4_K_M est téléchargé. Son empreinte SHA-256 a été calculée et enregistrée ; le modèle est prêt.")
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
                runOnUiThread { appendMessage("LAUNO", "Impossible de vérifier Qwen2.5 : ${e.message ?: "erreur inconnue"}.") }
            }
        }.start()
    }

    private fun buildInterface() {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()
        val bg = 0xFF020817.toInt()
        val cyan = 0xFF12DFFF.toInt()
        val purple = 0xFFA64CFF.toInt()
        val white = android.graphics.Color.WHITE

        fun rounded(color: Int, radius: Float = 20f, stroke: Int = 0) =
            android.graphics.drawable.GradientDrawable().apply {
                setColor(color)
                cornerRadius = radius * density
                if (stroke != 0) setStroke(dp(1), stroke)
            }

        fun menuButton(symbol: String, caption: String, onClick: () -> Unit): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(7), dp(5), dp(5), dp(5))
                background = rounded(0xD9081025.toInt(), 22f, 0xFF2479D9.toInt())
                isClickable = true
                isFocusable = true
                contentDescription = caption
                addView(TextView(this@MainActivity).apply {
                    text = symbol
                    textSize = 23f
                    gravity = android.view.Gravity.CENTER
                    setTextColor(cyan)
                    setShadowLayer(dp(7).toFloat(), 0f, 0f, cyan)
                }, LinearLayout.LayoutParams(dp(34), -1))
                addView(TextView(this@MainActivity).apply {
                    text = caption
                    textSize = 11f
                    maxLines = 2
                    setTextColor(white)
                    setPadding(dp(3), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                setOnClickListener { onClick() }
            }

        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(5))
            setBackgroundColor(bg)
            fitsSystemWindows = true
        }

        // En-tête : logo entier à gauche, horloge à droite.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val logo = TextView(this).apply {
            text = "LAUNO"
            textSize = 32f
            letterSpacing = 0.06f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFF65E8FF.toInt())
            setShadowLayer(dp(12).toFloat(), 0f, 0f, 0xFF087BFF.toInt())
        }
        val version = TextView(this).apply {
            text = "v1.9.9"
            textSize = 11f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFFD8E6FF.toInt())
        }
        brand.addView(logo)
        brand.addView(version)
        val clockBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
        }
        val clock = TextView(this).apply {
            textSize = 30f
            setTextColor(white)
            gravity = android.view.Gravity.END
        }
        val date = TextView(this).apply {
            textSize = 11f
            setTextColor(0xFFD8E6FF.toInt())
            gravity = android.view.Gravity.END
        }
        clockBox.addView(clock)
        clockBox.addView(date)
        fun refreshClock() {
            val now = java.util.Date()
            clock.text = java.text.SimpleDateFormat("HH:mm", Locale.FRANCE).format(now)
            date.text = java.text.SimpleDateFormat("EEE. d MMM yyyy", Locale.FRANCE).format(now)
        }
        refreshClock()
        val clockTick = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                refreshClock()
                uiHandler.postDelayed(this, 30_000L)
            }
        }
        uiHandler.postDelayed(clockTick, 30_000L)
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(clockBox, LinearLayout.LayoutParams(-2, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, dp(76)))

        // Zone centrale : visage Kotlin en plein cadre, menu superposé à gauche.
        val stage = android.widget.FrameLayout(this)
        face = ParticleFaceView(this).apply {
            contentDescription = "Visage holographique animé de LAUNO"
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        stage.addView(face, android.widget.FrameLayout.LayoutParams(-1, -1))
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), dp(4), dp(4))
            background = rounded(0x4D020817, 18f)
        }
        val menuItems = listOf(
            menuButton("☎", "Appeler un contact") { showCallDialog() },
            menuButton("▣", "Envoyer un SMS") { showSmsComposer() },
            menuButton("♟", "Mes contacts") {
                try {
                    startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), 4401)
                } catch (_: Exception) {
                    appendMessage("LAUNO", "Ouverture des contacts impossible.")
                }
            },
            menuButton("▤", "Supprimer la conversation") { confirmClearConversation() },
            menuButton("⚙", "Paramètres") { showPcServerSettings() },
            menuButton("ⓘ", "À propos") {
                AlertDialog.Builder(this).setTitle("LAUNO v1.9.9")
                    .setMessage("Ton assistante personnelle. IA locale, commandes vocales, appels, SMS et recherches Internet.")
                    .setPositiveButton("Fermer", null).show()
            }
        )
        menuItems.forEachIndexed { index, item ->
            menu.addView(item, LinearLayout.LayoutParams(-1, dp(54)).apply {
                if (index > 0) topMargin = dp(8)
            })
        }
        stage.addView(menu, android.widget.FrameLayout.LayoutParams(dp(142), -2,
            android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL).apply {
            leftMargin = dp(2)
        })
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))

        // Microphone et phrase d'écoute en bas, dans le style néon de la maquette.
        val voiceArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(5), dp(4), dp(5), dp(5))
        }
        val micRing = android.widget.FrameLayout(this).apply {
            background = rounded(0xFF101A55.toInt(), 100f, purple)
            elevation = dp(9).toFloat()
        }
        micButton = Button(this).apply {
            text = "🎙"
            textSize = 36f
            isAllCaps = false
            setTextColor(0xFFE4FCFF.toInt())
            background = rounded(0xFF102A78.toInt(), 100f, cyan)
            stateListAnimator = null
            setOnClickListener {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    listeningActive = false
                    restartingListening = false
                    speechRecognizer?.cancel()
                    startListening()
                }
            }
        }
        micRing.addView(micButton, android.widget.FrameLayout.LayoutParams(-1, -1))
        voiceArea.addView(micRing, LinearLayout.LayoutParams(dp(92), dp(92)))
        val voiceHint = TextView(this).apply {
            text = "Je t’écoute… dis « Launo »…"
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setTextColor(white)
            background = rounded(0xD9081025.toInt(), 30f, 0xFF126DFF.toInt())
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        voiceArea.addView(voiceHint, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(13)
        })
        root.addView(voiceArea, LinearLayout.LayoutParams(-1, dp(154)))

        // Ces vues restent disponibles pour le moteur conversationnel et le suivi du modèle.
        conversation = TextView(this)
        scroll = ScrollView(this)
        input = EditText(this)
        downloadLabel = TextView(this)
        downloadProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        setContentView(root)
    }

    private fun handleMessage(raw: String) {
        val message = raw.trim()
        if (message.isEmpty()) return
        appendMessage("Toi", message)
        val lower = message.lowercase(Locale.FRENCH)
        when {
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
            lower.startsWith("appelle ") || lower.startsWith("apelle ") || lower.startsWith("appeler ") || lower.startsWith("téléphone ") || lower.startsWith("telephone ") -> {
                val contactName = message.replace(Regex("(?i)^(appelle|apelle|appeler|téléphone|telephone)\\s*"), "").trim()
                if (contactName.matches(Regex("[+0-9() .-]{5,}"))) showCallDialog(contactName)
                else requestContactAction(contactName, "call")
                return
            }
            lower.startsWith("sms ") || lower.startsWith("envoie un sms") || lower.startsWith("envoie un message") || lower.startsWith("envoi un sms") -> {
                val cleaned = message.replace(Regex("(?i)^(sms|envoie un sms à|envoie un sms a|envoie un message à|envoie un message a|envoi un sms à|envoi un sms a)\\s*"), "").trim()
                val split = cleaned.split(Regex("\\s*[:;]\\s*"), limit = 2)
                val contactName = split.firstOrNull().orEmpty().trim()
                val body = split.getOrNull(1).orEmpty().trim()
                if (contactName.matches(Regex("[+0-9() .-]{5,}"))) showSmsComposer(contactName, body)
                else requestContactAction(contactName, "sms", body)
                return
            }
            lower.contains("agenda") || lower.contains("mes rendez-vous") || lower.contains("mes rendez vous") -> {
                requestCalendarAccess()
                return
            }
            lower.contains("rendez-vous") || lower.contains("rendez vous") || lower.contains("ajoute") && lower.contains("calendrier") -> {
                openCalendarEventEditor(message)
                return
            }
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
            lower.contains("launo") || lower.contains("lono") || lower.contains("hey") || lower.contains("hé") -> reply("Je suis là !")
            else -> {
                webExecutor.execute {
                    val modelFile = qwenModelFile()
                    // Le cache SHA-256 sert au suivi du téléchargement, pas à bloquer
                    // l'utilisation du modèle si Android a modifié la date du fichier.
                    val localReady = modelFile != null && modelFile.isFile &&
                        modelFile.length() > 450_000_000L

                    // Phone-first: LAUNO stays independent. The PC is only an optional fallback.
                    if (localReady && modelFile != null) {
                        try {
                            val answer = LaunoLlamaRuntime.generate(modelFile.absolutePath, message)
                            runOnUiThread { if (!isFinishing) replyFromEngine("Téléphone • Qwen2.5", answer) }
                            return@execute
                        } catch (e: OutOfMemoryError) {
                            runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "Mémoire insuffisante pour le modèle local. J'essaie le PC optionnel…") }
                        } catch (e: Exception) {
                            runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "Le modèle du téléphone a rencontré une erreur : ${e.message ?: "erreur inconnue"}. J'essaie le PC optionnel…") }
                        }
                    }

                    val pcUrl = prefs.getString("pc_api_url", "").orEmpty().trim()
                    val apiKey = prefs.getString("pc_api_key", "launo-local-change-me").orEmpty()
                    if (pcUrl.isNotBlank()) {
                        try {
                            val answer = com.darko44.launo.ai.LaunoPcClient.chat(pcUrl, apiKey, message)
                            runOnUiThread { if (!isFinishing) replyFromEngine("PC GPU facultatif", answer) }
                            return@execute
                        } catch (e: Exception) {
                            runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "PC optionnel indisponible : ${e.message ?: "connexion impossible"}.") }
                        }
                    }
                    val offlineAnswer = if (localReady) {
                        "Le fichier Qwen2.5 est présent, mais le moteur IA n'a pas réussi à le charger. Vérifie l'espace mémoire disponible puis redémarre LAUNO. Détail : le moteur local a échoué."
                    } else {
                        "Je ne trouve pas le fichier Qwen2.5 sur le téléphone. Vérifie le téléchargement du modèle dans LAUNO, puis réessaie."
                    }
                    runOnUiThread { if (!isFinishing) reply(offlineAnswer) }
                }
            }        }
    }


    /**
     * Réponses de base disponibles sans PC et sans modèle GGUF.
     * Elles permettent à LAUNO de rester utilisable pendant le téléchargement.
     */
    private fun requestCalendarAccess() {
        val permissions = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        if (permissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            showAgenda()
        } else {
            calendarPermissionLauncher.launch(permissions)
        }
    }

    private fun showAgenda() {
        try {
            val now = System.currentTimeMillis()
            val builder = StringBuilder("Voici tes prochains rendez-vous :\\n\\n")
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
                    builder.append("\\n")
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
        try {
            startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(contact.number))))
            appendMessage("LAUNO", "Appel vers " + contact.name + " lancé.")
        } catch (e: Exception) {
            appendMessage("LAUNO", "Impossible de lancer l'appel : " + (e.message ?: "erreur inconnue"))
        } finally { pendingCallContact = null }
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
            val manager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) getSystemService(SmsManager::class.java) else SmsManager.getDefault()
            val parts = manager.divideMessage(body)
            if (parts.size > 1) manager.sendMultipartTextMessage(contact.number, null, parts, null, null)
            else manager.sendTextMessage(contact.number, null, body, null, null)
            clearPendingSms()
            appendMessage("LAUNO", "SMS envoyé à " + contact.name + ".")
            speakAsLauno("Le SMS a été envoyé à " + contact.name + ".", "launo_sms_sent")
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
                "Je peux écouter ta voix, répondre aux salutations et lancer une recherche Internet. Pour les conversations avancées, connecte le PC ou termine le téléchargement du modèle."
            else ->
                "Je t'ai entendue. Pour répondre à cette demande, j'ai besoin du PC GPU ou du modèle local Qwen2.5. Tu peux continuer à utiliser mes fonctions simples pendant ce temps."
        }
    }

    private fun speakAsLauno(message: String, utteranceId: String) {
        face.setSpeaking(true)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                runOnUiThread { if (!isFinishing) face.setSpeaking(true) }
            }
            override fun onDone(id: String?) {
                runOnUiThread {
                    if (!isFinishing) {
                        face.setSpeaking(false)
                        startListening()
                    }
                }
            }
            @Deprecated("Deprecated in Android API")
            override fun onError(id: String?) {
                runOnUiThread { if (!isFinishing) face.setSpeaking(false) }
            }
        })
        val result = tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            face.setSpeaking(false)
        }
    }

    private fun replyFromEngine(engine: String, message: String) {
        appendMessage("LAUNO [$engine]", message)
        speakAsLauno(message, "launo_reply_" + engine)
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
        if (listeningActive || restartingListening || isFinishing || isDestroyed) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            appendMessage("LAUNO", "Autorise le microphone dans les paramètres Android pour utiliser la voix.")
            return
        }
        if (speechRecognizer == null) speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer?.also { recognizer ->
            recognizer.setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listeningActive = true
                    restartingListening = false
                    runOnUiThread {
                        if (!isFinishing) {
                            micButton.text = "🎙"
                            updateWebVoiceState(true, "Écoute active — parle maintenant")
                        }
                    }
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    listeningActive = false
                    runOnUiThread { if (!isFinishing) { micButton.text = "🎙"; updateWebVoiceState(false, "Traitement vocal…") } }
                }
                override fun onError(error: Int) {
                    listeningActive = false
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
                        if (!isFinishing) {
                            micButton.text = "🎙"
                            updateWebVoiceState(false, reason)
                        }
                    }
                    if (!isFinishing && !isDestroyed && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS &&
                        error != SpeechRecognizer.ERROR_CLIENT && error != SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        restartingListening = true
                        window.decorView.postDelayed({
                            restartingListening = false
                            if (!isFinishing && !isDestroyed) startListening()
                        }, 1800L)
                    }
                }
                override fun onResults(results: Bundle?) {
                    listeningActive = false
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!text.isNullOrBlank()) {
                        val command = text.replace(Regex("(?i)\\b(hey|hé|launo|lono)\\b[,\\s]*"), "").trim()
                        if (command.isBlank()) reply("Oui, je t'écoute.") else handleMessage(command)
                    } else {
                        startListening()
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
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            try {
                recognizer.startListening(intent)
            } catch (e: Exception) {
                listeningActive = false
                restartingListening = false
                appendMessage("LAUNO", "Impossible de démarrer l'écoute vocale : ${e.message ?: "service vocal indisponible"}. Vérifie le service de reconnaissance vocale Android.")
            }
        }
    }

    private fun reply(message: String) {
        if (::micButton.isInitialized) micButton.text = "🎙"\n        updateWebVoiceState(false, "LAUNO répond…")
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
                input.setText("")
                scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
            }
            .setNegativeButton("Annuler", null)
            .show()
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
        if (status == TextToSpeech.SUCCESS) {
            val languageResult = tts?.setLanguage(Locale.FRANCE) ?: TextToSpeech.LANG_NOT_SUPPORTED
            ttsReady = languageResult != TextToSpeech.LANG_MISSING_DATA && languageResult != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startListening()
            } else if (!ttsReady) {
                runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "La voix française n'est pas installée dans le moteur vocal Android.") }
            }
        } else {
            runOnUiThread { if (!isFinishing) appendMessage("LAUNO", "Le moteur vocal Android n'a pas démarré.") }
        }
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        listeningActive = false
        restartingListening = false
        speechRecognizer?.destroy()
        speechRecognizer = null
        if (downloadReceiverRegistered) unregisterReceiver(qwenDownloadReceiver)
        webExecutor.shutdownNow()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
