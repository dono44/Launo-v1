package com.darko44.launo.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.getOfflineTtsConfig
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Voix neuronale locale de LAUNO.
 * Modèle Piper français SIWIS exécuté par sherpa-onnx sur le CPU du téléphone.
 */
object LaunoNeuralVoice {
    private const val MODEL_NAME = "fr_FR-siwis-medium.onnx"
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var engine: OfflineTts? = null
    @Volatile private var modelDirectory: File? = null
    @Volatile private var loadError: String = ""
    private val speaking = AtomicBoolean(false)

    fun installFromArchive(context: Context, archive: File): Boolean {
        val root = File(context.filesDir, "launo_voice").apply { mkdirs() }
        val temp = File(context.cacheDir, "launo_voice_extract").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))).use { tar ->
                var entry = tar.nextTarEntry
                val buffer = ByteArray(64 * 1024)
                while (entry != null) {
                    val out = File(temp, entry.name).canonicalFile
                    require(out.path.startsWith(temp.canonicalPath + File.separator) || out == temp) {
                        "Entrée d'archive invalide"
                    }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { output ->
                            while (true) {
                                val n = tar.read(buffer)
                                if (n <= 0) break
                                output.write(buffer, 0, n)
                            }
                        }
                    }
                    entry = tar.nextTarEntry
                }
            }
            val model = temp.walkTopDown().firstOrNull { it.isFile && it.name == MODEL_NAME }
                ?: throw IllegalStateException("Modèle vocal français absent de l'archive")
            val sourceDir = model.parentFile ?: throw IllegalStateException("Dossier modèle introuvable")
            val dataDir = sourceDir.walkTopDown().firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }
                ?: temp.walkTopDown().firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }
                ?: throw IllegalStateException("Données de prononciation françaises absentes")
            val tokens = sourceDir.walkTopDown().firstOrNull { it.isFile && it.name == "tokens.txt" }
                ?: throw IllegalStateException("Fichier tokens.txt absent")
            val targetModel = File(root, MODEL_NAME)
            sourceDir.copyRecursively(root, overwrite = true)
            if (!File(root, MODEL_NAME).exists()) model.copyTo(targetModel, overwrite = true)
            if (!File(root, "espeak-ng-data").exists()) dataDir.copyRecursively(File(root, "espeak-ng-data"), overwrite = true)
            if (!File(root, "tokens.txt").exists()) tokens.copyTo(File(root, "tokens.txt"), overwrite = true)
            archive.delete()
            temp.deleteRecursively()
            modelDirectory = root
            return loadEngine(root)
        } catch (e: Exception) {
            temp.deleteRecursively()
            throw e
        }
    }

    fun loadInstalled(context: Context): Boolean {
        val root = File(context.filesDir, "launo_voice")
        if (!File(root, MODEL_NAME).isFile || !File(root, "tokens.txt").isFile ||
            !File(root, "espeak-ng-data").isDirectory) return false
        modelDirectory = root
        return loadEngine(root)
    }

    private fun loadEngine(root: File): Boolean {
        return try {
            engine?.release()
            val config = getOfflineTtsConfig(
                modelDir = root.absolutePath,
                modelName = MODEL_NAME,
                acousticModelName = "",
                vocoder = "",
                voices = "",
                lexicon = "",
                dataDir = File(root, "espeak-ng-data").absolutePath,
                dictDir = "",
                ruleFsts = "",
                ruleFars = "",
                numThreads = 2
            )
            engine = OfflineTts(config = config)
            loadError = ""
            true
        } catch (e: Exception) {
            engine = null
            loadError = (e.message ?: e.javaClass.simpleName).take(500)
            false
        }
    }

    fun lastError(): String = loadError

    fun isReady(): Boolean = engine != null

    fun speak(text: String, onFinished: (Boolean) -> Unit): Boolean {
        val tts = engine ?: return false
        if (!speaking.compareAndSet(false, true)) return false
        worker.execute {
            var track: AudioTrack? = null
            var success = false
            try {
                // Génération complète sans callback JNI : évite de faire transiter
                // des tableaux audio Kotlin à travers un callback natif pendant la synthèse.
                val safeText = text.trim().take(500)
                check(safeText.isNotBlank()) { "Texte vocal vide" }
                val generated = tts.generateWithConfig(
                    text = safeText,
                    config = GenerationConfig(sid = 0, speed = 0.96f)
                )
                val samples = generated.samples
                val rate = generated.sampleRate
                check(rate in 8000..96000) { "Fréquence audio invalide : $rate" }
                check(samples.isNotEmpty()) { "Piper n'a produit aucun échantillon audio" }

                val encoding = AudioFormat.ENCODING_PCM_16BIT
                val minBytes = AudioTrack.getMinBufferSize(
                    rate, AudioFormat.CHANNEL_OUT_MONO, encoding
                )
                check(minBytes > 0) { "AudioTrack buffer invalide : $minBytes" }
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(encoding)
                    .build()
                track = AudioTrack(
                    attributes, format, maxOf(minBytes, rate),
                    AudioTrack.MODE_STREAM, android.media.AudioManager.AUDIO_SESSION_ID_GENERATE
                )
                check(track.state == AudioTrack.STATE_INITIALIZED) { "AudioTrack non initialisé" }
                track.play()
                check(track.playState == AudioTrack.PLAYSTATE_PLAYING) { "AudioTrack n'a pas démarré" }

                val chunkSize = 4096
                var offset = 0
                while (offset < samples.size && speaking.get()) {
                    val count = minOf(chunkSize, samples.size - offset)
                    val pcm = ShortArray(count) { i ->
                        (samples[offset + i].coerceIn(-1.0f, 1.0f) * 32767.0f).toInt().toShort()
                    }
                    val written = track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
                    check(written > 0) { "Écriture audio impossible : $written" }
                    offset += written
                }
                check(speaking.get()) { "Lecture interrompue" }
                success = true
                loadError = ""
            } catch (e: Exception) {
                loadError = (e.message ?: e.javaClass.simpleName).take(500)
            } finally {
                try { track?.pause() } catch (_: Exception) { }
                try { track?.flush() } catch (_: Exception) { }
                try { track?.stop() } catch (_: Exception) { }
                try { track?.release() } catch (_: Exception) { }
                speaking.set(false)
                val result = success
                main.post { onFinished(result) }
            }
        }
        return true
    }

    fun stop() {
        speaking.set(false)
    }
}
